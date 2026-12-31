package com.flipkart.grayskull.spimpl.audit;

import com.flipkart.grayskull.spi.AsyncAuditLogger;
import com.flipkart.grayskull.spi.models.AuditEntry;
import com.flipkart.grayskull.spi.repositories.AuditEntryRepository;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Saves read audits on a virtual thread. A failed save (for example the audit store being down while the secret read
 * itself succeeded) is logged and counted in {@code audit-log-error}; nobody reads the task's Future, so without this
 * the audit would vanish silently.
 */
@Slf4j
@AllArgsConstructor
public class SimpleAsyncAuditLogger implements AsyncAuditLogger {

    static final String AUDIT_ERROR_METRIC = "audit-log-error";

    private final AuditEntryRepository auditEntryRepository;
    private final MeterRegistry meterRegistry;
    private final ExecutorService executorService = Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("async-audit-logger").factory());

    @Override
    public void log(AuditEntry auditEntry) {
        executorService.execute(() -> {
            try {
                auditEntryRepository.save(auditEntry);
            } catch (RuntimeException e) {
                log.error("Failed to save audit {} (action={}, project={}, resource={})", auditEntry.getId(), auditEntry.getAction(),
                        auditEntry.getProjectId(), auditEntry.getResourceName(), e);
                meterRegistry.counter(AUDIT_ERROR_METRIC, "action", "save", "exception", e.getClass().getSimpleName()).increment();
            }
        });
    }

    @PreDestroy
    public void shutdown() {
        executorService.shutdown();
    }
}
