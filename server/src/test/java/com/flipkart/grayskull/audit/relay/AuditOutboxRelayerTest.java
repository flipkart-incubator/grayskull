package com.flipkart.grayskull.audit.relay;

import com.flipkart.grayskull.audit.mysql.MysqlAuditStore;
import com.flipkart.grayskull.entities.AuditOutboxEntity;
import com.flipkart.grayskull.entities.AuditSyncStatus;
import com.flipkart.grayskull.spimpl.repositories.mongo.AuditOutboxMongoRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuditOutboxRelayerTest {

    private final AuditOutboxMongoRepository outboxRepository = mock();
    private final MysqlAuditStore auditStore = mock();
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final AuditRelayerProperties properties = new AuditRelayerProperties();
    private AuditOutboxRelayer relayer;

    @BeforeEach
    void setUp() {
        properties.setBatchSize(2);
        relayer = new AuditOutboxRelayer(outboxRepository, auditStore, properties, meterRegistry);
        when(outboxRepository.markSynced(anyCollection(), any())).thenAnswer(inv -> (long) ((Collection<?>) inv.getArgument(0)).size());
    }

    @Test
    void tick_disabled_doesNothing() {
        properties.setEnabled(false);

        relayer.tick();

        verifyNoInteractions(outboxRepository, auditStore);
    }

    @Test
    void tick_copiesBatchesUntilEmpty_thenMarksSyncedAndPurges() {
        AuditOutboxEntity a = entry("a");
        AuditOutboxEntity b = entry("b");
        AuditOutboxEntity c = entry("c");
        when(outboxRepository.findPending(eq(2), any())).thenReturn(List.of(a, b)).thenReturn(List.of(c));
        when(outboxRepository.deleteSyncedBefore(any())).thenReturn(4L);
        when(auditStore.insertIsolatingBadRows(anyCollection())).thenReturn(new MysqlAuditStore.InsertResult(2, List.of()));

        relayer.tick();

        verify(auditStore).insertIsolatingBadRows(List.of(a, b));
        verify(auditStore).insertIsolatingBadRows(List.of(c));
        verify(outboxRepository).markSynced(eq(List.of("a", "b")), any());
        verify(outboxRepository).markSynced(eq(List.of("c")), any());
        assertThat(meterRegistry.counter("audit.relayer.runs").count()).isEqualTo(1);
        assertThat(meterRegistry.counter("audit.relayer.synced").count()).isEqualTo(3);
        assertThat(meterRegistry.counter("audit.relayer.purged").count()).isEqualTo(4);
    }

    @Test
    void tick_mysqlUnavailable_stopsTheRun_leavesBatchPending_andStillPurges() {
        AuditOutboxEntity a = entry("a");
        AuditOutboxEntity b = entry("b");
        when(outboxRepository.findPending(eq(2), any())).thenReturn(List.of(a, b));
        doThrow(new DataAccessResourceFailureException("mysql down")).when(auditStore).insertIsolatingBadRows(anyCollection());

        relayer.tick();

        verify(auditStore, times(1)).insertIsolatingBadRows(anyCollection());
        verify(outboxRepository, never()).recordFailure(any(), any());
        verify(outboxRepository, never()).markSynced(anyCollection(), any());
        verify(outboxRepository).deleteSyncedBefore(any());
        assertThat(meterRegistry.counter("audit.relayer.failures").count()).isEqualTo(1);
    }

    @Test
    void tick_badRowInBatch_isRetriedNextRun_andHealthyRowsStillSync() {
        AuditOutboxEntity good = entry("good");
        AuditOutboxEntity bad = entry("bad");
        when(outboxRepository.findPending(eq(2), any())).thenReturn(List.of(bad, good)).thenReturn(List.of());
        when(auditStore.insertIsolatingBadRows(List.of(bad, good))).thenReturn(new MysqlAuditStore.InsertResult(1,
                List.of(new MysqlAuditStore.RejectedEntry(bad, new DataIntegrityViolationException("Data too long")))));
        when(outboxRepository.recordFailure(eq("bad"), contains("Data too long"))).thenReturn(1);

        relayer.tick();

        verify(outboxRepository).markSynced(eq(List.of("good")), any());
        verify(outboxRepository, never()).markFailed(any());
        // the failed entry is left out of the rest of this run (the same set is passed to both lookups)
        verify(outboxRepository, times(2)).findPending(2, Set.of("bad"));
        assertThat(meterRegistry.counter("audit.relayer.retries").count()).isEqualTo(1);
        assertThat(meterRegistry.counter("audit.relayer.parked").count()).isZero();
        assertThat(meterRegistry.counter("audit.relayer.failures").count()).isZero();
    }

    @Test
    void tick_badRowFailingForTheThirdTime_isParkedAsFailed() {
        AuditOutboxEntity bad = entry("bad");
        when(outboxRepository.findPending(eq(2), any())).thenReturn(List.of(bad)).thenReturn(List.of());
        when(auditStore.insertIsolatingBadRows(anyCollection())).thenReturn(new MysqlAuditStore.InsertResult(0,
                List.of(new MysqlAuditStore.RejectedEntry(bad, new DataIntegrityViolationException("Data too long")))));
        when(outboxRepository.recordFailure(eq("bad"), any())).thenReturn(3);

        relayer.tick();

        verify(outboxRepository).markFailed("bad");
        assertThat(meterRegistry.counter("audit.relayer.parked").count()).isEqualTo(1);
    }

    @Test
    void tick_maxRuntimeReached_leavesTheRestForTheNextRun() {
        properties.setMaxRuntime(Duration.ZERO);

        relayer.tick();

        verify(outboxRepository, never()).findPending(anyInt(), any());
        verify(outboxRepository).deleteSyncedBefore(any());
    }

    @Test
    void tick_purgeFailure_doesNotFailTheDrain() {
        when(outboxRepository.findPending(eq(2), any())).thenReturn(List.of());
        when(outboxRepository.deleteSyncedBefore(any())).thenThrow(new DataAccessResourceFailureException("mongo down"));

        relayer.tick();

        assertThat(meterRegistry.counter("audit.relayer.failures").count()).isZero();
    }

    private static AuditOutboxEntity entry(String id) {
        return AuditOutboxEntity.builder().id(id).projectId("p").action("CREATE_SECRET")
                .timestamp(Instant.parse("2026-10-01T00:00:00Z")).syncStatus(AuditSyncStatus.PENDING).build();
    }
}
