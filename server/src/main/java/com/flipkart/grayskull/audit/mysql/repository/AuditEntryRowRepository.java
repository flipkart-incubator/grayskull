package com.flipkart.grayskull.audit.mysql.repository;

import com.flipkart.grayskull.audit.mysql.entity.AuditEntryRow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Set;

public interface AuditEntryRowRepository extends JpaRepository<AuditEntryRow, String> {

    /** Audit ids among {@code auditIds} that are already stored; used to skip duplicates before inserting. */
    @Query("select r.auditId from AuditEntryRow r where r.auditId in :auditIds")
    Set<String> findExistingAuditIds(@Param("auditIds") Collection<String> auditIds);
}
