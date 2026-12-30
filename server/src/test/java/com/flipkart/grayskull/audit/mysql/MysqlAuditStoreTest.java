package com.flipkart.grayskull.audit.mysql;

import com.flipkart.grayskull.audit.AuditIds;
import com.flipkart.grayskull.audit.mysql.entity.AuditEntryRow;
import com.flipkart.grayskull.audit.mysql.repository.AuditEntryRowRepository;
import com.flipkart.grayskull.configuration.AuditQueryConfiguration;
import com.flipkart.grayskull.exception.BadRequestException;
import com.flipkart.grayskull.mappers.AuditEntryRowMapper;
import com.flipkart.grayskull.spi.models.AuditEntry;
import jakarta.persistence.EntityManager;
import jakarta.persistence.QueryTimeoutException;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaQuery;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionSystemException;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

class MysqlAuditStoreTest {

    private final AuditEntryRowRepository repository = mock();
    private final MysqlAuditStore store = new MysqlAuditStore(repository, new AuditQueryConfiguration("svc:", "ldap:"),
            Mappers.getMapper(AuditEntryRowMapper.class), mock(PlatformTransactionManager.class));

    @Test
    @SuppressWarnings("unchecked")
    void insertMissing_skipsStoredAndRepeatedEvents() {
        UUID storedId = UUID.randomUUID();
        UUID freshId = UUID.randomUUID();
        AuditEntry stored = AuditEntry.builder().id(storedId.toString()).projectId("p").userId("svc:app").build();
        AuditEntry fresh = AuditEntry.builder().id(freshId.toString()).projectId("p").userId("ldap:jane").build();
        AuditEntry freshAgain = AuditEntry.builder().id(freshId.toString()).projectId("p").userId("ldap:jane").build();
        when(repository.findExistingAuditIds(anyCollection())).thenReturn(Set.of(storedId.toString()));

        int inserted = store.insertMissing(List.of(stored, fresh, freshAgain));

        assertThat(inserted).isEqualTo(1);
        ArgumentCaptor<List<AuditEntryRow>> captor = ArgumentCaptor.forClass(List.class);
        verify(repository).saveAll(captor.capture());
        assertThat(captor.getValue()).singleElement().satisfies(row -> {
            assertThat(row.getAuditId()).isEqualTo(freshId.toString());
            assertThat(row.getUserType()).isEqualTo("HUMAN");
            assertThat(row.isNew()).isTrue();
        });
    }

    @Test
    void insertMissing_emptyInput_touchesNothing() {
        assertThat(store.insertMissing(List.of())).isZero();
        verifyNoInteractions(repository);
    }

    @Test
    @SuppressWarnings("unchecked")
    void insertMissing_fallsBackToTheLogId_andDerivesUserTypeFromPrefix() {
        AuditEntry readAudit = AuditEntry.builder().projectId("p").userId("svc:job").metadata(Map.of("logId", "n.1.t")).build();
        AuditEntry other = AuditEntry.builder().id("o").projectId("p").userId("other").build();
        AuditEntry anonymous = AuditEntry.builder().id("a").projectId("p").build();

        store.insertMissing(List.of(readAudit, other, anonymous));

        ArgumentCaptor<List<AuditEntryRow>> captor = ArgumentCaptor.forClass(List.class);
        verify(repository).saveAll(captor.capture());
        assertThat(captor.getValue()).hasSize(3);
        assertThat(captor.getValue().get(2).getUserType()).isEqualTo("OTHER");
        AuditEntryRow row = captor.getValue().get(0);
        assertThat(row.getAuditId()).isEqualTo(AuditIds.stored(readAudit));
        assertThat(row.getUserType()).isEqualTo("SERVICE");
        assertThat(row.getMetadata()).containsEntry("logId", "n.1.t");
        assertThat(captor.getValue().get(1).getUserType()).isEqualTo("OTHER");
    }

    @Test
    @SuppressWarnings("unchecked")
    void findByFilters_queryTimeout_asksTheCallerToNarrowTheQuery() {
        EntityManager entityManager = mock(EntityManager.class, RETURNS_DEEP_STUBS);
        TypedQuery<AuditEntryRow> pageQuery = mock();
        when(entityManager.createQuery(any(CriteriaQuery.class))).thenReturn(pageQuery);
        when(pageQuery.setFirstResult(anyInt())).thenReturn(pageQuery);
        when(pageQuery.setMaxResults(anyInt())).thenReturn(pageQuery);
        when(pageQuery.setHint(anyString(), any())).thenReturn(pageQuery);
        when(pageQuery.getResultList()).thenThrow(new QueryTimeoutException("statement cancelled"));
        ReflectionTestUtils.setField(store, "entityManager", entityManager);
        AuditQuery query = new AuditQuery("p", null, null, "READ_SECRET", null, null);

        assertThrows(BadRequestException.class, () -> store.findByFilters(query, 0, 10));
        // the 5 second timeout must be asked of MySQL, or a slow query would never raise QueryTimeoutException
        verify(pageQuery).setHint("jakarta.persistence.query.timeout", 5000);
    }

    @Test
    @SuppressWarnings("unchecked")
    void countByFilters_queryTimeout_asksTheCallerToNarrowTheQuery() {
        EntityManager entityManager = mock(EntityManager.class, RETURNS_DEEP_STUBS);
        TypedQuery<Long> countQuery = mock();
        when(entityManager.createQuery(any(CriteriaQuery.class))).thenReturn(countQuery);
        when(countQuery.setHint(anyString(), any())).thenReturn(countQuery);
        when(countQuery.getSingleResult()).thenThrow(new QueryTimeoutException("statement cancelled"));
        ReflectionTestUtils.setField(store, "entityManager", entityManager);

        assertThrows(BadRequestException.class, () -> store.countByFilters(new AuditQuery("p", null, null, null, null, null)));
        verify(countQuery).setHint("jakarta.persistence.query.timeout", 5000);
    }

    @Test
    void insertIsolatingBadRows_healthyBatch_insertsInOneCall() {
        AuditEntry a = AuditEntry.builder().id(UUID.randomUUID().toString()).projectId("a").build();
        AuditEntry b = AuditEntry.builder().id(UUID.randomUUID().toString()).projectId("b").build();

        MysqlAuditStore.InsertResult result = store.insertIsolatingBadRows(List.of(a, b));

        assertThat(result.inserted()).isEqualTo(2);
        assertThat(result.rejected()).isEmpty();
        verify(repository, times(1)).saveAll(anyList());
    }

    @Test
    void insertIsolatingBadRows_badRow_isRejected_andHealthyRowsStillInserted() {
        AuditEntry good = AuditEntry.builder().id(UUID.randomUUID().toString()).projectId("good").build();
        AuditEntry bad = AuditEntry.builder().id(UUID.randomUUID().toString()).projectId("bad").build();
        failSavingBadRows();

        MysqlAuditStore.InsertResult result = store.insertIsolatingBadRows(List.of(bad, good));

        assertThat(result.inserted()).isEqualTo(1);
        assertThat(result.rejected()).singleElement().satisfies(r -> {
            assertThat(r.entry()).isSameAs(bad);
            assertThat(r.cause()).isInstanceOf(DataIntegrityViolationException.class);
        });
    }

    @Test
    void insertIsolatingBadRows_mysqlUnavailable_propagates_andDoesNotRetryRowByRow() {
        AuditEntry a = AuditEntry.builder().id(UUID.randomUUID().toString()).build();
        AuditEntry b = AuditEntry.builder().id(UUID.randomUUID().toString()).build();
        when(repository.saveAll(anyList())).thenThrow(new DataAccessResourceFailureException("mysql down"));

        assertThrows(DataAccessResourceFailureException.class, () -> store.insertIsolatingBadRows(List.of(a, b)));

        verify(repository, times(1)).saveAll(anyList());
    }

    @Test
    void insertIsolatingBadRows_mysqlDownDuringRowByRow_propagates_andRejectsNothing() {
        AuditEntry bad = AuditEntry.builder().id(UUID.randomUUID().toString()).projectId("bad").build();
        AuditEntry other = AuditEntry.builder().id(UUID.randomUUID().toString()).projectId("other").build();
        AtomicInteger saves = new AtomicInteger();
        when(repository.saveAll(anyList())).thenAnswer(inv -> {
            throw saves.incrementAndGet() == 1 ? new DataIntegrityViolationException("bad") : new DataAccessResourceFailureException("mysql down");
        });

        assertThrows(DataAccessResourceFailureException.class, () -> store.insertIsolatingBadRows(List.of(bad, other)));
    }

    @Test
    void insertIsolatingBadRows_rowStoredByAnotherWriterInTheMeantime_countsAsStored() {
        AuditEntry entry = AuditEntry.builder().id(UUID.randomUUID().toString()).build();
        AtomicInteger lookups = new AtomicInteger();
        // lookups 1 and 2 (batch, row) find nothing; the unique key then rejects the insert; lookup 3 finds the other writer's row
        when(repository.findExistingAuditIds(anyCollection())).thenAnswer(inv ->
                lookups.incrementAndGet() < 3 ? Set.of() : new HashSet<>((Collection<String>) inv.getArgument(0)));
        when(repository.saveAll(anyList())).thenThrow(new DataIntegrityViolationException("Duplicate entry"));

        MysqlAuditStore.InsertResult result = store.insertIsolatingBadRows(List.of(entry));

        assertThat(result.rejected()).isEmpty();
        assertThat(result.inserted()).isZero();
    }

    @Test
    void isTransient_telling_outage_from_bad_row() {
        assertThat(MysqlAuditStore.isTransient(new DataAccessResourceFailureException("down"))).isTrue();
        assertThat(MysqlAuditStore.isTransient(new CannotCreateTransactionException("no connection"))).isTrue();
        // cannot be told apart from an outage, so the run stops and retries
        assertThat(MysqlAuditStore.isTransient(new TransactionSystemException("commit failed"))).isTrue();
        assertThat(MysqlAuditStore.isTransient(new DataIntegrityViolationException("Data too long"))).isFalse();
        // a row violation surfacing at commit, wrapped in a transaction exception, is still a bad row
        assertThat(MysqlAuditStore.isTransient(new TransactionSystemException("commit failed", new DataIntegrityViolationException("Data too long")))).isFalse();
        assertThat(MysqlAuditStore.isTransient(new IllegalStateException("bug"))).isFalse();
    }

    private void failSavingBadRows() {
        when(repository.saveAll(anyList())).thenAnswer(inv -> {
            List<AuditEntryRow> rows = inv.getArgument(0);
            if (rows.stream().anyMatch(row -> "bad".equals(row.getProjectId()))) {
                throw new DataIntegrityViolationException("Data too long for column 'user_id'");
            }
            return rows;
        });
    }
}
