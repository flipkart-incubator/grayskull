package com.flipkart.grayskull.audit.mysql;

import com.flipkart.grayskull.audit.mysql.entity.AuditEntryRow;
import com.flipkart.grayskull.audit.mysql.repository.AuditEntryRowRepository;
import com.flipkart.grayskull.configuration.AuditQueryConfiguration;
import com.flipkart.grayskull.exception.BadRequestException;
import com.flipkart.grayskull.mappers.AuditEntryRowMapper;
import com.flipkart.grayskull.spi.models.AuditEntry;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.PersistenceException;
import jakarta.persistence.QueryTimeoutException;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.util.*;
import java.util.function.Function;

import static com.flipkart.grayskull.audit.mysql.AuditRowSpecifications.*;

/**
 * Reads and writes audit rows in MySQL. Inserts are idempotent: rows whose id is already stored are skipped,
 * so re-sending a batch after a failure never creates duplicates.
 * Reads are single SELECTs and run without a transaction, which saves the begin, commit and read-only round trips.
 */
@Service
public class MysqlAuditStore {

    private static final String QUERY_TIMEOUT_HINT = "jakarta.persistence.query.timeout";

    /**
     * Longest an audit API query may run. Reads are index range scans, so this only stops filter combinations (or very
     * deep offsets) that would walk a large part of an index; the caller is asked to narrow the query instead.
     */
    private static final int QUERY_TIMEOUT_MS = 5_000;

    /**
     * Server-side limit: MySQL stops the statement itself, so it does not keep running after the client gives up.
     * The JDBC timeout (whole seconds, enforced by the driver) is one second longer and only a backstop.
     */
    private static final String MAX_EXECUTION_TIME_HINT = "MAX_EXECUTION_TIME(" + QUERY_TIMEOUT_MS + ")";
    private static final int JDBC_TIMEOUT_MS = QUERY_TIMEOUT_MS + 1_000;

    /** MySQL error "Query execution was interrupted, maximum statement execution time exceeded". */
    private static final int ER_QUERY_TIMEOUT = 3024;

    private final AuditEntryRowRepository repository;
    private final AuditQueryConfiguration auditConfig;
    private final AuditEntryRowMapper rowMapper;

    @PersistenceContext(unitName = MysqlAuditConfiguration.PERSISTENCE_UNIT)
    private EntityManager entityManager;

    public MysqlAuditStore(AuditEntryRowRepository repository, AuditQueryConfiguration auditConfig, AuditEntryRowMapper rowMapper) {
        this.repository = repository;
        this.auditConfig = auditConfig;
        this.rowMapper = rowMapper;
    }

    /**
     * Inserts the entries that are not stored yet, in one transaction (batched by Hibernate).
     *
     * @return number of rows inserted
     */
    @Transactional(transactionManager = MysqlAuditConfiguration.TRANSACTION_MANAGER)
    public int insertMissing(Collection<? extends AuditEntry> entries) {
        // LinkedHashMap preserves insertion order; rows from the same batch stay grouped for better buffer locality
        Map<String, AuditEntryRow> rows = new LinkedHashMap<>();
        for (AuditEntry entry : entries) {
            AuditEntryRow row = rowMapper.toRow(entry, userType(entry.getUserId()));
            rows.putIfAbsent(row.getAuditId(), row);
        }
        if (rows.isEmpty()) {
            return 0;
        }

        Set<String> existing = repository.findExistingAuditIds(rows.keySet());
        List<AuditEntryRow> missing = rows.values().stream().filter(row -> !existing.contains(row.getAuditId())).toList();
        repository.saveAll(missing);
        return missing.size();
    }

    /**
     * One page of the audit API, newest first ({@code ts desc, id desc}; the auto-increment id breaks timestamp ties).
     * <p>
     * The page's row keys are found first and its rows read after: skipping {@code offset} entries then walks only
     * index entries (every index holds ts and the row key), instead of reading the full row of every skipped entry.
     *
     * @throws BadRequestException if the query runs longer than {@link #QUERY_TIMEOUT_MS}
     */
    public List<AuditEntry> findByFilters(AuditQuery query, int offset, int limit) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Long> keyQuery = cb.createQuery(Long.class);
        Root<AuditEntryRow> root = keyQuery.from(AuditEntryRow.class);
        keyQuery.select(root.get(SEQ));
        where(keyQuery, root, cb, query);
        keyQuery.orderBy(cb.desc(root.get(TS)), cb.desc(root.get(SEQ)));
        List<Long> keys = withTimeout(entityManager.createQuery(keyQuery).setFirstResult(offset).setMaxResults(limit), TypedQuery::getResultList);
        if (keys.isEmpty()) {
            return List.of();
        }

        CriteriaQuery<AuditEntryRow> rowQuery = cb.createQuery(AuditEntryRow.class);
        Root<AuditEntryRow> row = rowQuery.from(AuditEntryRow.class);
        rowQuery.where(row.get(SEQ).in(keys));
        Map<Long, AuditEntryRow> rows = new HashMap<>();
        withTimeout(entityManager.createQuery(rowQuery), TypedQuery::getResultList).forEach(r -> rows.put(r.getSeq(), r));
        return keys.stream().map(rows::get).filter(Objects::nonNull).map(rowMapper::toEntry).toList();
    }

    /**
     * Number of entries matching the filters.
     *
     * @throws BadRequestException if the query runs longer than {@link #QUERY_TIMEOUT_MS}
     */
    public long countByFilters(AuditQuery query) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Long> countQuery = cb.createQuery(Long.class);
        Root<AuditEntryRow> root = countQuery.from(AuditEntryRow.class);
        // count the primary key, which every index holds; count(root) would count audit_id and read every matching row
        countQuery.select(cb.count(root.get(SEQ)));
        where(countQuery, root, cb, query);
        return withTimeout(entityManager.createQuery(countQuery), TypedQuery::getSingleResult);
    }

    private static void where(CriteriaQuery<?> criteriaQuery, Root<AuditEntryRow> root, CriteriaBuilder cb, AuditQuery query) {
        Predicate predicate = matching(query).toPredicate(root, criteriaQuery, cb);
        // null when no filter is given (Hibernate rejects where(null))
        if (predicate != null) {
            criteriaQuery.where(predicate);
        }
    }

    private static <R, T> T withTimeout(TypedQuery<R> query, Function<TypedQuery<R>, T> execute) {
        query.unwrap(org.hibernate.query.Query.class).addQueryHint(MAX_EXECUTION_TIME_HINT);
        try {
            return execute.apply(query.setHint(QUERY_TIMEOUT_HINT, JDBC_TIMEOUT_MS));
        } catch (QueryTimeoutException e) {
            throw queryTooSlow();
        } catch (PersistenceException e) {
            if (isMaxExecutionTimeExceeded(e)) {
                throw queryTooSlow();
            }
            throw e;
        }
    }

    // not IllegalArgumentException: the @Repository adapter would translate that into a 500
    private static BadRequestException queryTooSlow() {
        return new BadRequestException("Audit query took too long; narrow it with afterTimestamp or a more specific filter.");
    }

    private static boolean isMaxExecutionTimeExceeded(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql && sql.getErrorCode() == ER_QUERY_TIMEOUT) {
                return true;
            }
        }
        return false;
    }

    private String userType(String userId) {
        if (userId != null && userId.startsWith(auditConfig.getServiceUserPrefix())) {
            return "SERVICE";
        }
        if (userId != null && userId.startsWith(auditConfig.getHumanUserPrefix())) {
            return "HUMAN";
        }
        return "OTHER";
    }
}
