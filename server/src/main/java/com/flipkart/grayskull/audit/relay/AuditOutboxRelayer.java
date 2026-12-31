package com.flipkart.grayskull.audit.relay;

import com.flipkart.grayskull.audit.mysql.MysqlAuditStore;
import com.flipkart.grayskull.entities.AuditOutboxEntity;
import com.flipkart.grayskull.spi.models.AuditEntry;
import com.flipkart.grayskull.spimpl.repositories.mongo.AuditOutboxMongoRepository;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Copies write audits from the MongoDB outbox to MySQL, then purges old SYNCED entries. Runs on one pod at a time
 * (ShedLock).
 * <p>
 * Each batch is inserted in one MySQL transaction and marked SYNCED only after it commits. If MySQL is unavailable,
 * the run stops: the transaction is rolled back, the entries stay PENDING and the next run retries them. A crash
 * between the commit and the SYNCED update only re-sends the batch, and the insert skips rows that already exist.
 * <p>
 * If a batch fails for another reason, one bad row would roll back the whole batch and, being the oldest, block every
 * run. {@link MysqlAuditStore#insertIsolatingBadRows} then retries it row by row. A row that fails alone gets its retryCount and lastError updated and is
 * left out for the rest of this run, so it is retried once per run; the healthy rows keep draining. After
 * {@code maxRetries} failed runs it is parked as FAILED (counted in {@code audit.relayer.parked}).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuditOutboxRelayer {

    static final String JOB_NAME = "auditOutboxRelayer";
    private static final int MAX_ERROR_LENGTH = 500;
    private final AuditOutboxMongoRepository outboxRepository;
    private final MysqlAuditStore auditStore;
    private final AuditRelayerProperties properties;
    private final MeterRegistry meterRegistry;

    @Scheduled(cron = "${grayskull.audit.relayer.cron:0 * * * * *}")
    @SchedulerLock(name = JOB_NAME, lockAtMostFor = "${grayskull.audit.relayer.lock-at-most-for:PT6M}", lockAtLeastFor = "${grayskull.audit.relayer.lock-at-least-for:PT30S}")
    public void tick() {
        if (!properties.isEnabled()) {
            log.debug("Audit outbox relayer is disabled");
            return;
        }
        // counted only on the pod holding the lock; sum across pods to alert when no pod has run the relayer
        meterRegistry.counter("audit.relayer.runs").increment();

        try {
            drainPending();
        } catch (Exception e) {
            meterRegistry.counter("audit.relayer.failures").increment();
            log.error("Audit outbox relayer drain failed; the remaining PENDING entries are retried in the next run", e);
        }

        try {
            purgeOldSynced();
        } catch (Exception e) {
            meterRegistry.counter("audit.relayer.purge.failures").increment();
            log.error("Audit outbox relayer purge failed", e);
        }
    }

    private void drainPending() {
        Instant deadline = Instant.now().plus(properties.getMaxRuntime());
        long synced = 0;
        // entries that failed on their own in this run; they are retried in the next run, not again right away
        Set<String> failedThisRun = new HashSet<>();
        List<AuditOutboxEntity> batch;
        do {
            if (!Instant.now().isBefore(deadline)) {
                log.info("Audit outbox relayer hit max runtime {}; the rest is left for the next run", properties.getMaxRuntime());
                break;
            }
            batch = outboxRepository.findPending(properties.getBatchSize(), failedThisRun);
            if (batch.isEmpty()) {
                break;
            }
            List<String> stored = insertIsolatingBadRows(batch, failedThisRun);
            long marked = outboxRepository.markSynced(stored, Instant.now());
            synced += marked;
            meterRegistry.counter("audit.relayer.synced").increment(marked);
        } while (batch.size() == properties.getBatchSize());
        if (synced > 0) {
            log.info("Audit outbox relayer drain complete synced={}", synced);
        }
    }

    /**
     * Inserts the batch (the store isolates a bad row from the healthy ones) and records a failed attempt for the rows
     * the store rejected.
     *
     * @return ids of the entries now stored in MySQL
     */
    private List<String> insertIsolatingBadRows(List<AuditOutboxEntity> batch, Set<String> failedThisRun) {
        MysqlAuditStore.InsertResult result = auditStore.insertIsolatingBadRows(batch);
        Set<AuditEntry> rejected = Collections.newSetFromMap(new IdentityHashMap<>());
        for (MysqlAuditStore.RejectedEntry r : result.rejected()) {
            rejected.add(r.entry());
            AuditOutboxEntity entry = (AuditOutboxEntity) r.entry();
            recordFailure(entry, r.cause());
            failedThisRun.add(entry.getId());
        }
        return batch.stream().filter(entry -> !rejected.contains(entry)).map(AuditOutboxEntity::getId).toList();
    }

    private void recordFailure(AuditOutboxEntity entry, RuntimeException e) {
        String error = e.getClass().getSimpleName() + ": " + e.getMessage();
        int attempts = outboxRepository.recordFailure(entry.getId(), error.substring(0, Math.min(error.length(), MAX_ERROR_LENGTH)));
        meterRegistry.counter("audit.relayer.retries").increment();
        if (attempts >= properties.getMaxRetries()) {
            outboxRepository.markFailed(entry.getId());
            meterRegistry.counter("audit.relayer.parked").increment();
            log.error("Audit outbox entry {} failed {} times; parked as FAILED. Replay it by setting it back to PENDING", entry.getId(), attempts, e);
        } else {
            log.warn("Audit outbox entry {} cannot be stored (attempt {} of {}); retried in the next run", entry.getId(), attempts, properties.getMaxRetries(), e);
        }
    }

    private void purgeOldSynced() {
        Instant cutoff = Instant.now().minus(properties.getPurgeAfter());
        long purged = outboxRepository.deleteSyncedBefore(cutoff);
        if (purged > 0) {
            meterRegistry.counter("audit.relayer.purged").increment(purged);
            log.info("Audit outbox relayer purge complete purged={} cutoff={}", purged, cutoff);
        }
    }
}
