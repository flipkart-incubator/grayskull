package com.flipkart.grayskull.audit.mysql;

import com.flipkart.grayskull.audit.AuditIds;
import com.flipkart.grayskull.audit.UserType;
import com.flipkart.grayskull.audit.mysql.entity.AuditEntryRow;
import com.flipkart.grayskull.audit.mysql.repository.AuditEntryRowRepository;
import com.flipkart.grayskull.configuration.AuditQueryConfiguration;
import com.flipkart.grayskull.exception.BadRequestException;
import com.flipkart.grayskull.mappers.AuditEntryRowMapper;
import com.flipkart.grayskull.spi.models.AuditEntry;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.QueryTimeoutException;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLRecoverableException;
import java.sql.SQLTransientException;
import java.util.*;
import java.util.function.Function;

import static com.flipkart.grayskull.audit.mysql.AuditRowSpecifications.*;

/**
 * Reads and writes audit rows in MySQL. Inserts are idempotent: rows whose id is already stored are skipped,
 * so re-sending a batch after a failure never creates duplicates.
 * Reads are single SELECTs and run without a transaction, which saves the begin, commit and read-only round trips.
 */
@Slf4j
@Service
public class MysqlAuditStore {

    private static final String QUERY_TIMEOUT_HINT = "jakarta.persistence.query.timeout";

    /**
     * Longest an audit API query may run. Reads are index range scans, so this only stops filter combinations (or very
     * deep offsets) that would walk a large part of an index; the caller is asked to narrow the query instead.
     */
    private static final int QUERY_TIMEOUT_MS = 5_000;

    private final AuditEntryRowRepository repository;
    private final AuditQueryConfiguration auditConfig;
    private final AuditEntryRowMapper rowMapper;
    private final TransactionTemplate transaction;

    /** An entry MySQL refuses on its own (not because MySQL is unavailable), with the reason. */
    public record RejectedEntry(AuditEntry entry, RuntimeException cause) {
    }

    /**
     * Outcome of {@link #insertIsolatingBadRows}: every entry that is not in {@code rejected} is stored, either
     * inserted now or already there.
     */
    public record InsertResult(int inserted, List<RejectedEntry> rejected) {
    }

    @PersistenceContext(unitName = MysqlAuditConfiguration.PERSISTENCE_UNIT)
    private EntityManager entityManager;

    public MysqlAuditStore(AuditEntryRowRepository repository, AuditQueryConfiguration auditConfig, AuditEntryRowMapper rowMapper,
                           @Qualifier(MysqlAuditConfiguration.TRANSACTION_MANAGER) PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.auditConfig = auditConfig;
        this.rowMapper = rowMapper;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /**
     * Inserts the entries that are not stored yet, in one transaction (batched by Hibernate). One bad entry fails the
     * whole call; use {@link #insertIsolatingBadRows} when the entries should not block each other.
     *
     * @return number of rows inserted
     */
    @Transactional(transactionManager = MysqlAuditConfiguration.TRANSACTION_MANAGER)
    public int insertMissing(Collection<? extends AuditEntry> entries) {
        return insertMissingRows(entries);
    }

    /**
     * Inserts the entries that are not stored yet, so that one bad entry cannot block the others. The batch goes in
     * one transaction; if that fails for a reason that is not MySQL being unavailable, the entries are retried one
     * per transaction. An entry that still fails alone is returned in {@link InsertResult#rejected()}; what to do with
     * it (park it, count it) is the caller's decision. An entry another writer stored in the meantime counts as stored.
     *
     * @throws RuntimeException if MySQL is unavailable or busy (see {@link #isTransient}); nothing is rejected then,
     *                          and entries stored so far are skipped as duplicates when the call is repeated
     */
    public InsertResult insertIsolatingBadRows(Collection<? extends AuditEntry> entries) {
        try {
            return new InsertResult(transaction.execute(status -> insertMissingRows(entries)), List.of());
        } catch (RuntimeException e) {
            if (isTransient(e)) {
                throw e;
            }
            log.warn("Audit batch of {} failed to insert; retrying row by row to isolate the bad row", entries.size(), e);
        }
        int inserted = 0;
        List<RejectedEntry> rejected = new ArrayList<>();
        for (AuditEntry entry : entries) {
            try {
                inserted += transaction.execute(status -> insertMissingRows(List.of(entry)));
            } catch (RuntimeException e) {
                if (isTransient(e)) {
                    throw e;
                }
                if (!isStored(entry)) {
                    rejected.add(new RejectedEntry(entry, e));
                }
            }
        }
        return new InsertResult(inserted, rejected);
    }

    /**
     * MySQL being unavailable or busy says nothing about a row. A row-level failure ({@link DataIntegrityViolationException},
     * e.g. a value too long for its column) is checked first, because it can arrive wrapped in a transaction exception.
     * A transaction exception without such a cause cannot be told apart from an outage and counts as transient.
     */
    public static boolean isTransient(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof DataIntegrityViolationException) {
                return false;
            }
        }
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof TransientDataAccessException || t instanceof DataAccessResourceFailureException
                    || t instanceof TransactionException || t instanceof SQLTransientException || t instanceof SQLRecoverableException) {
                return true;
            }
        }
        return false;
    }

    private int insertMissingRows(Collection<? extends AuditEntry> entries) {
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

    private boolean isStored(AuditEntry entry) {
        return !repository.findExistingAuditIds(Set.of(AuditIds.stored(entry))).isEmpty();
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
        try {
            return execute.apply(query.setHint(QUERY_TIMEOUT_HINT, QUERY_TIMEOUT_MS));
        } catch (QueryTimeoutException e) {
            // not IllegalArgumentException: the @Repository adapter would translate that into a 500
            throw new BadRequestException("Audit query took too long; narrow it with afterTimestamp or a more specific filter.");
        }
    }

    private String userType(String userId) {
        if (userId != null && userId.startsWith(auditConfig.getServiceUserPrefix())) {
            return UserType.SERVICE.name();
        }
        if (userId != null && userId.startsWith(auditConfig.getHumanUserPrefix())) {
            return UserType.HUMAN.name();
        }
        return UserType.OTHER.name();
    }
}
