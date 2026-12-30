package com.flipkart.grayskull.audit.mysql.repository;

import com.flipkart.grayskull.audit.mysql.entity.AuditCheckpointRow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

public interface AuditCheckpointRowRepository extends JpaRepository<AuditCheckpointRow, String> {

    /**
     * Creates the checkpoint or refreshes it, atomically, so two first commits of the same node cannot collide on the
     * key. The checkpoint is a heartbeat: the node's buffer numbers its rows from 1 again after a restart, so
     * {@code lastLogId} is the position of the latest flush, not a high-water mark.
     */
    @Modifying
    @Query(value = "INSERT INTO audit_checkpoint (name, last_log_id, updated_at) VALUES (:name, :lastLogId, :updatedAt) "
            + "ON DUPLICATE KEY UPDATE last_log_id = VALUES(last_log_id), updated_at = VALUES(updated_at)",
            nativeQuery = true)
    void advance(@Param("name") String name, @Param("lastLogId") long lastLogId, @Param("updatedAt") Instant updatedAt);
}
