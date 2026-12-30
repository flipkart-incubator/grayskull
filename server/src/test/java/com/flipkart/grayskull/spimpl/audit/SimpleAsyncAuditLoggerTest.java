package com.flipkart.grayskull.spimpl.audit;

import com.flipkart.grayskull.spi.models.AuditEntry;
import com.flipkart.grayskull.spi.repositories.AuditEntryRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.*;

class SimpleAsyncAuditLoggerTest {

    private final AuditEntryRepository repository = mock();
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final SimpleAsyncAuditLogger logger = new SimpleAsyncAuditLogger(repository, meterRegistry);

    @Test
    void log_savesTheEntry() {
        AuditEntry entry = AuditEntry.builder().id("a").build();

        logger.log(entry);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> verify(repository).save(entry));
        assertThat(meterRegistry.getMeters()).isEmpty();
    }

    @Test
    void log_failedSave_isCounted_insteadOfVanishingSilently() {
        AuditEntry entry = AuditEntry.builder().id("a").action("READ_SECRET").build();
        when(repository.save(entry)).thenThrow(new DataAccessResourceFailureException("mysql down"));

        logger.log(entry);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(meterRegistry.counter("audit-log-error", "action", "save", "exception", "DataAccessResourceFailureException").count()).isEqualTo(1));
    }
}
