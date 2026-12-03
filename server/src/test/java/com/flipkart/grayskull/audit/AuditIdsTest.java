package com.flipkart.grayskull.audit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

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
}
