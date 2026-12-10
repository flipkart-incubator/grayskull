package com.flipkart.grayskull.audit.mysql;

import com.flipkart.grayskull.spi.models.AuditEntry;
import lombok.experimental.UtilityClass;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Audit ids and stored timestamps of audit rows.
 * <p>
 * An audit gets its id once, where it is created, from the request's MDC ({@link com.flipkart.grayskull.audit.AuditIds}),
 * and keeps it in the outbox or Derby through every retry; it is stored as the row's unique audit_id, so a re-sent
 * copy is detected as a duplicate.
 */
@UtilityClass
public class AuditEventIds {

    /** Metadata key the Derby flush adds to read audits ({@code node.rowId.timestamp}). */
    public static final String LOG_ID_KEY = "logId";

    /**
     * Stored audit id (a UUID string): the audit's own id when that is a UUID. Other ids (MongoDB ObjectIds of older
     * entries or of a backfill) and entries buffered by Derby before they had an id (their log id) are hashed into a
     * stable UUID. Entries with neither are written once, so a random id is enough.
     */
    public static String auditId(AuditEntry entry) {
        String id = entry.getId() != null ? entry.getId() : logId(entry);
        if (id == null) {
            return UUID.randomUUID().toString();
        }
        try {
            return UUID.fromString(id).toString();
        } catch (IllegalArgumentException notAUuid) {
            return UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8)).toString();
        }
    }

    /** MySQL {@code DATETIME(6)} keeps microseconds; truncating up front keeps stored and returned values equal. */
    public static Instant toStoredTimestamp(Instant timestamp) {
        return (timestamp == null ? Instant.now() : timestamp).truncatedTo(ChronoUnit.MICROS);
    }

    private static String logId(AuditEntry entry) {
        return entry.getMetadata() == null ? null : entry.getMetadata().get(LOG_ID_KEY);
    }
}
