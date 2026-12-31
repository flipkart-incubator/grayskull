package com.flipkart.grayskull.mappers;

import com.flipkart.grayskull.entities.AuditOutboxEntity;
import com.flipkart.grayskull.spi.models.AuditEntry;
import org.mapstruct.*;

@Mapper(componentModel = MappingConstants.ComponentModel.SPRING)
@AnnotateWith(GeneratedMapper.class)
public interface AuditOutboxMapper {

    /**
     * Maps a write audit to a new PENDING outbox entry. The entry keeps the audit's id (from {@code AuditIds}),
     * so every retry of the relayer sends the same id and the audit store skips the copies it already has.
     *
     * @param auditEntry the audit to queue for the audit store
     * @return new AuditOutboxEntity object
     */
    @Mapping(target = "syncStatus", constant = "PENDING")
    @Mapping(target = "syncedAt", ignore = true)
    @Mapping(target = "retryCount", ignore = true)
    @Mapping(target = "lastError", ignore = true)
    AuditOutboxEntity toPendingEntry(AuditEntry auditEntry);
}
