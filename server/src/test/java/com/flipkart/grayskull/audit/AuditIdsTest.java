package com.flipkart.grayskull.audit;

import com.flipkart.grayskull.spi.AuditFlushStore;
import com.flipkart.grayskull.spi.models.AuditEntry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AuditIdsTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void auditsOfARequest_useTheRequestAuditId_batchAuditsGetOneIdPerSecret() {
        String requestAuditId = UUID.randomUUID().toString();
        MDC.put(AuditIds.MDC_KEY, requestAuditId);

        Set<String> batchIds = Set.of(AuditIds.forSecret("p", "a"), AuditIds.forSecret("p", "b"),
                AuditIds.forSecret("q", "a"), AuditIds.forSecret("p.a", "b"), AuditIds.forSecret("p", "a.b"));

        assertThat(AuditIds.current()).isEqualTo(requestAuditId);
        assertThat(batchIds).hasSize(5).doesNotContain(requestAuditId).allSatisfy(id -> assertThat(UUID.fromString(id)).isNotNull());
        // a retry of the same request item keeps its id
        assertThat(AuditIds.forSecret("p", "a")).isEqualTo(AuditIds.forSecret("p", "a"));
    }

    @Test
    void outsideARequest_returnsRandomIds() {
        assertThat(AuditIds.current()).isNotEqualTo(AuditIds.current());
    }

    @Test
    void stored_isTheEntryIdWhenItIsAUuid() {
        UUID auditId = UUID.randomUUID();

        assertThat(AuditIds.stored(AuditEntry.builder().id(auditId.toString()).build())).isEqualTo(auditId.toString());
    }

    @Test
    void stored_hashesOtherIds_andFallsBackToTheDerbyLogId() {
        AuditEntry objectIdEntry = AuditEntry.builder().id("6ad07ae2b00167a9daf53c44").build();
        AuditEntry bufferedWithoutId = AuditEntry.builder().metadata(Map.of(AuditFlushStore.LOG_ID_KEY, "node.5.2026-10-01T00:00:00Z")).build();

        assertThat(AuditIds.stored(objectIdEntry))
                .isEqualTo(UUID.nameUUIDFromBytes("6ad07ae2b00167a9daf53c44".getBytes(StandardCharsets.UTF_8)).toString());
        assertThat(AuditIds.stored(bufferedWithoutId))
                .isEqualTo(UUID.nameUUIDFromBytes("node.5.2026-10-01T00:00:00Z".getBytes(StandardCharsets.UTF_8)).toString());
        assertThat(AuditIds.stored(AuditEntry.builder().build())).isNotNull();
    }
}
