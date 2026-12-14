package com.flipkart.grayskull.audit.mysql;

import com.flipkart.grayskull.audit.mysql.entity.AuditEntryRow;
import com.flipkart.grayskull.audit.mysql.repository.AuditEntryRowRepository;
import com.flipkart.grayskull.configuration.AuditQueryConfiguration;
import com.flipkart.grayskull.exception.BadRequestException;
import com.flipkart.grayskull.mappers.AuditEntryRowMapper;
import com.flipkart.grayskull.spi.models.AuditEntry;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import jakarta.persistence.QueryTimeoutException;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaQuery;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.*;

class MysqlAuditStoreTest {

    private final AuditEntryRowRepository repository = mock();
    private final MysqlAuditStore store = new MysqlAuditStore(repository, new AuditQueryConfiguration("svc:", "ldap:"),
            Mappers.getMapper(AuditEntryRowMapper.class));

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
        assertThat(row.getAuditId()).isEqualTo(AuditEventIds.auditId(readAudit));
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
        org.hibernate.query.Query<?> hibernateQuery = mock();
        when(pageQuery.unwrap(org.hibernate.query.Query.class)).thenReturn((org.hibernate.query.Query) hibernateQuery);
        when(pageQuery.getResultList()).thenThrow(new QueryTimeoutException("statement cancelled"));
        ReflectionTestUtils.setField(store, "entityManager", entityManager);
        AuditQuery query = new AuditQuery("p", null, null, "READ_SECRET", null, null);

        assertThrows(BadRequestException.class, () -> store.findByFilters(query, 0, 10));
        verify(hibernateQuery).addQueryHint("MAX_EXECUTION_TIME(5000)");
    }

    @Test
    @SuppressWarnings("unchecked")
    void findByFilters_mysqlMaxExecutionTimeExceeded_asksTheCallerToNarrowTheQuery() {
        EntityManager entityManager = mock(EntityManager.class, RETURNS_DEEP_STUBS);
        TypedQuery<AuditEntryRow> pageQuery = mock();
        when(entityManager.createQuery(any(CriteriaQuery.class))).thenReturn(pageQuery);
        when(pageQuery.setFirstResult(anyInt())).thenReturn(pageQuery);
        when(pageQuery.setMaxResults(anyInt())).thenReturn(pageQuery);
        when(pageQuery.setHint(anyString(), any())).thenReturn(pageQuery);
        when(pageQuery.unwrap(org.hibernate.query.Query.class)).thenReturn(mock(org.hibernate.query.Query.class));
        // MySQL error 3024 is not mapped to a timeout by Hibernate
        when(pageQuery.getResultList()).thenThrow(new PersistenceException(new SQLException("maximum statement execution time exceeded", "HY000", 3024)));
        ReflectionTestUtils.setField(store, "entityManager", entityManager);

        assertThrows(BadRequestException.class, () -> store.findByFilters(new AuditQuery("p", null, null, null, null, null), 0, 10));
    }
}
