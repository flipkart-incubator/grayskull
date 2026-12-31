package com.flipkart.grayskull.entities;

import com.flipkart.grayskull.spi.models.AuditEntry;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * A write audit saved in the same MongoDB transaction as the secret change, waiting to be copied to the audit store.
 */
@SuperBuilder(toBuilder = true)
@Getter
@Setter
@NoArgsConstructor
@Document(collection = "auditOutbox")
@CompoundIndexes({
        @CompoundIndex(name = "pending_idx", def = "{'timestamp': 1}", partialFilter = "{'syncStatus': 'PENDING'}", background = true),
        @CompoundIndex(name = "synced_idx", def = "{'syncedAt': 1}", partialFilter = "{'syncStatus': 'SYNCED'}", background = true),
        @CompoundIndex(name = "failed_idx", def = "{'timestamp': 1}", partialFilter = "{'syncStatus': 'FAILED'}", background = true)
})
public class AuditOutboxEntity extends AuditEntry {

    private AuditSyncStatus syncStatus;

    /** When the entry reached the audit store; drives the purge. */
    private Instant syncedAt;

    /** How often the relayer failed to store this entry for a reason that retrying cannot fix. */
    private int retryCount;

    /** Message of the last such failure; tells an operator why the entry is FAILED. */
    private String lastError;

    @Id
    @Override
    public String getId() {
        return super.getId();
    }
}
