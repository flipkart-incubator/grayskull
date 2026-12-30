package com.flipkart.grayskull.mappers;

import com.flipkart.grayskull.spi.models.AuditEntry;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class AuditEntryRowMapperTest {

    private final AuditEntryRowMapper mapper = Mappers.getMapper(AuditEntryRowMapper.class);

    @Test
    void toRow_truncatesTheTimestampToMicros_andFillsAMissingOne() {
        AuditEntry entry = AuditEntry.builder().timestamp(Instant.parse("2026-10-15T07:03:32.553594615Z")).build();

        assertThat(mapper.toRow(entry, "OTHER").getTs()).isEqualTo(Instant.parse("2026-10-15T07:03:32.553594Z"));
        assertThat(mapper.toRow(AuditEntry.builder().build(), "OTHER").getTs()).isNotNull();
    }
}
