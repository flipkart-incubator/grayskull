package com.flipkart.grayskull.spimpl.repositories.mongo;

import com.flipkart.grayskull.entities.AuditOutboxEntity;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * Status operations on the audit outbox. Marking SYNCED is conditional on the entry still being PENDING,
 * so an entry an operator parked as FAILED is never flipped back.
 */
public interface AuditOutboxMongoRepositoryCustom {

    /** Oldest PENDING entries first (except {@code excludeIds}), read from the primary so freshly committed entries are visible. */
    List<AuditOutboxEntity> findPending(int limit, Collection<String> excludeIds);

    long markSynced(Collection<String> ids, Instant syncedAt);

    /**
     * Records a failed attempt on a PENDING entry: retryCount + 1 and the reason in lastError. The entry stays PENDING.
     *
     * @return the new retryCount
     */
    int recordFailure(String id, String error);

    /** Parks a PENDING entry as FAILED; it is skipped until an operator sets it back to PENDING. */
    void markFailed(String id);

    long deleteSyncedBefore(Instant cutoff);
}
