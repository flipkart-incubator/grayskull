package com.flipkart.grayskull.mappers;

import com.flipkart.grayskull.audit.mysql.AuditEventIds;
import com.flipkart.grayskull.audit.mysql.entity.AuditEntryRow;
import com.flipkart.grayskull.spi.models.AuditEntry;
import org.mapstruct.*;

@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, imports = AuditEventIds.class)
@AnnotateWith(GeneratedMapper.class)
public interface AuditEntryRowMapper {

    /**
     * Maps an audit to a new MySQL row. The row keeps the audit's own id (see {@link AuditEventIds#auditId}), so a
     * re-sent copy of the same audit is detected as a duplicate; MySQL assigns the auto-increment key.
     *
     * @param auditEntry the audit to store
     * @param userType   SERVICE, HUMAN or OTHER, derived from the configured user id prefixes
     * @return new AuditEntryRow object
     */
    @Mapping(target = "auditId", expression = "java(AuditEventIds.auditId(auditEntry))")
    @Mapping(target = "seq", ignore = true)
    @Mapping(target = "ts", expression = "java(AuditEventIds.toStoredTimestamp(auditEntry.getTimestamp()))")
    @Mapping(target = "createdAt", ignore = true)
    AuditEntryRow toRow(AuditEntry auditEntry, String userType);

    /**
     * Maps a stored row back to the SPI model; the audit id becomes the entry id.
     *
     * @param row the stored audit row
     * @return new AuditEntry object
     */
    @Mapping(target = "id", source = "auditId")
    @Mapping(target = "timestamp", source = "ts")
    AuditEntry toEntry(AuditEntryRow row);
}
