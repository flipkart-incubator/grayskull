package com.flipkart.grayskull.audit.mysql;

import com.flipkart.grayskull.audit.mysql.entity.AuditCheckpointRow;
import com.flipkart.grayskull.audit.mysql.repository.AuditCheckpointRowRepository;
import com.flipkart.grayskull.spi.AuditFlushStore;
import com.flipkart.grayskull.spi.models.AuditEntry;
import org.springframework.stereotype.Component;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Derby flush target: the read-audit rows and the pod's checkpoint
 * ({@code audit_checkpoint}, name {@code derby:<node>}) commit in one MySQL transaction. The checkpoint is a
 * heartbeat; the pod keeps its own position in the buffer and the stale-buffer check reads its age.
 * <p>
 * If that transaction fails because of a bad row, the rows are retried one by one: rows MySQL cannot store are
 * logged and counted in {@code audit.derby.rejected} (the audit is lost, but it no longer blocks every later flush),
 * and the checkpoint then moves. If MySQL is unavailable the exception propagates and the buffer keeps the rows.
 */
@Slf4j
@Component
public class MysqlAuditFlushStore implements AuditFlushStore {

    static final String CHECKPOINT_PREFIX = "derby:";

    private final MysqlAuditStore store;
    private final AuditCheckpointRowRepository checkpointRepository;
    private final MeterRegistry meterRegistry;
    private final TransactionTemplate transaction;

    public MysqlAuditFlushStore(MysqlAuditStore store, AuditCheckpointRowRepository checkpointRepository, MeterRegistry meterRegistry,
                                @Qualifier(MysqlAuditConfiguration.TRANSACTION_MANAGER) PlatformTransactionManager transactionManager) {
        this.store = store;
        this.checkpointRepository = checkpointRepository;
        this.meterRegistry = meterRegistry;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    public void commitBatch(String nodeName, List<AuditEntry> entries, long maxId) {
        try {
            transaction.executeWithoutResult(status -> {
                store.insertMissing(entries);
                advance(nodeName, maxId);
            });
            return;
        } catch (RuntimeException e) {
            if (MysqlAuditStore.isTransient(e)) {
                throw e;
            }
            log.warn("Audit flush of {} entries for node {} failed; retrying row by row", entries.size(), nodeName, e);
        }
        for (MysqlAuditStore.RejectedEntry rejected : store.insertIsolatingBadRows(entries).rejected()) {
            AuditEntry entry = rejected.entry();
            meterRegistry.counter("audit.derby.rejected").increment();
            log.error("Audit {} (action={}, project={}, resource={}) cannot be stored and is dropped from the buffer",
                    entry.getId(), entry.getAction(), entry.getProjectId(), entry.getResourceName(), rejected.cause());
        }
        transaction.executeWithoutResult(status -> advance(nodeName, maxId));
    }

    @Override
    public Optional<Instant> lastCheckpointUpdate(String nodeName) {
        return checkpointRepository.findById(CHECKPOINT_PREFIX + nodeName).map(AuditCheckpointRow::getUpdatedAt);
    }

    @Override
    public void deleteCheckpoint(String nodeName) {
        checkpointRepository.deleteById(CHECKPOINT_PREFIX + nodeName);
    }

    private void advance(String nodeName, long maxId) {
        checkpointRepository.advance(CHECKPOINT_PREFIX + nodeName, maxId, Instant.now());
    }
}
