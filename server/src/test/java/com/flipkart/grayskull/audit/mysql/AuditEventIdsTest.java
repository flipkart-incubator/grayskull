package com.flipkart.grayskull.audit.mysql;

import com.flipkart.grayskull.spi.models.AuditEntry;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AuditEventIdsTest {

    @Test
    void auditId_isTheEntryIdWhenItIsAUuid() {
        UUID auditId = UUID.randomUUID();

        assertThat(AuditEventIds.auditId(AuditEntry.builder().id(auditId.toString()).build())).isEqualTo(auditId.toString());
    }

    @Test
    void auditId_hashesOtherIds_andFallsBackToTheDerbyLogId() {
        AuditEntry objectIdEntry = AuditEntry.builder().id("6ad07ae2b00167a9daf53c44").build();
        AuditEntry bufferedWithoutId = AuditEntry.builder().metadata(Map.of("logId", "node.5.2026-10-01T00:00:00Z")).build();

        assertThat(AuditEventIds.auditId(objectIdEntry))
                .isEqualTo(UUID.nameUUIDFromBytes("6ad07ae2b00167a9daf53c44".getBytes(StandardCharsets.UTF_8)).toString());
        assertThat(AuditEventIds.auditId(bufferedWithoutId)).isEqualTo(AuditEventIds.auditId(bufferedWithoutId));
        assertThat(AuditEventIds.auditId(AuditEntry.builder().build())).isNotNull();
    }

    @Test
    void storedTimestamp_isTruncatedToMicros() {
        assertThat(AuditEventIds.toStoredTimestamp(Instant.parse("2026-10-15T07:03:32.553594615Z")))
                .isEqualTo(Instant.parse("2026-10-15T07:03:32.553594Z"));
        assertThat(AuditEventIds.toStoredTimestamp(null)).isNotNull();
    }
}
