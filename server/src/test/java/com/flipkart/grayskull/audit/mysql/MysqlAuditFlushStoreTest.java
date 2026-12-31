package com.flipkart.grayskull.audit.mysql;

import com.flipkart.grayskull.audit.mysql.repository.AuditCheckpointRowRepository;
import com.flipkart.grayskull.spi.models.AuditEntry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * The checkpoint must never move past rows that were not stored, or Derby deletes them (rows {@code id <= maxId})
 * and the audits are gone.
 */
class MysqlAuditFlushStoreTest {

    private final MysqlAuditStore store = mock();
    private final AuditCheckpointRowRepository checkpoints = mock();
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final MysqlAuditFlushStore flushStore =
            new MysqlAuditFlushStore(store, checkpoints, meterRegistry, mock(PlatformTransactionManager.class));
    private final List<AuditEntry> batch = List.of(AuditEntry.builder().id("a").build(), AuditEntry.builder().id("b").build());

    @Test
    void commitBatch_storesTheRowsAndMovesTheCheckpoint() {
        flushStore.commitBatch("node", batch, 2);

        verify(store).insertMissing(batch);
        verify(checkpoints).advance(eq("derby:node"), eq(2L), any(Instant.class));
    }

    @Test
    void commitBatch_mysqlUnavailable_leavesTheCheckpointWhereItWas_andPropagates() {
        doThrow(new DataAccessResourceFailureException("mysql down")).when(store).insertMissing(anyCollection());

        assertThatThrownBy(() -> flushStore.commitBatch("node", batch, 2)).isInstanceOf(DataAccessResourceFailureException.class);

        verify(checkpoints, never()).advance(any(), anyLong(), any());
        verify(store, never()).insertIsolatingBadRows(anyCollection());
    }

    @Test
    void commitBatch_badRow_isDroppedAndCounted_thenTheCheckpointMoves() {
        doThrow(new DataIntegrityViolationException("Data too long")).when(store).insertMissing(anyCollection());
        when(store.insertIsolatingBadRows(batch)).thenReturn(new MysqlAuditStore.InsertResult(1,
                List.of(new MysqlAuditStore.RejectedEntry(batch.get(0), new DataIntegrityViolationException("Data too long")))));

        flushStore.commitBatch("node", batch, 2);

        assertThat(meterRegistry.counter("audit.derby.rejected").count()).isEqualTo(1);
        verify(checkpoints).advance(eq("derby:node"), eq(2L), any(Instant.class));
    }

    @Test
    void commitBatch_mysqlDownWhileIsolating_leavesTheCheckpointWhereItWas() {
        doThrow(new DataIntegrityViolationException("bad")).when(store).insertMissing(anyCollection());
        when(store.insertIsolatingBadRows(batch)).thenThrow(new DataAccessResourceFailureException("mysql down"));

        assertThatThrownBy(() -> flushStore.commitBatch("node", batch, 2)).isInstanceOf(DataAccessResourceFailureException.class);

        verify(checkpoints, never()).advance(any(), anyLong(), any());
    }

    @Test
    void checkpointHelpers_readAndDeleteTheNodesRow() {
        when(checkpoints.findById("derby:node")).thenReturn(java.util.Optional.empty());

        assertThat(flushStore.lastCheckpointUpdate("node")).isEmpty();
        flushStore.deleteCheckpoint("node");

        verify(checkpoints).deleteById("derby:node");
    }
}
