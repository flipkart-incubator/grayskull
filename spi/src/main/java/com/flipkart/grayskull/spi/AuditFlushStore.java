package com.flipkart.grayskull.spi;

import com.flipkart.grayskull.spi.models.AuditEntry;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Destination of the asynchronous (Derby-buffered) audit flush.
 * It stores flushed audit entries together with a per-node checkpoint, so retried batches never create duplicates.
 * The checkpoint is a heartbeat: the node's buffer is not resumed from it, only its age is read (to spot stale buffers).
 */
public interface AuditFlushStore {

    /**
     * Metadata key the flush adds to buffered audits that were buffered without an id ({@code node.rowId.timestamp});
     * the store derives a stable audit id from it.
     */
    String LOG_ID_KEY = "logId";

    /**
     * Stores the entries and moves the node's checkpoint to {@code maxId} atomically. An entry the store can never
     * accept (for example a value too long for its column) must not block the batch: the store skips it, logs it and
     * counts it, and the batch still completes.
     *
     * @param nodeName node (pod) whose local buffer is flushed
     * @param entries  entries read from the buffer, in buffer order
     * @param maxId    highest buffer row id contained in {@code entries}
     */
    void commitBatch(String nodeName, List<AuditEntry> entries, long maxId);

    /**
     * @param nodeName node (pod) whose local buffer is flushed
     * @return when the node's checkpoint last changed, if a checkpoint exists
     */
    Optional<Instant> lastCheckpointUpdate(String nodeName);

    /**
     * Deletes the node's checkpoint.
     *
     * @param nodeName node (pod) whose checkpoint is deleted
     */
    void deleteCheckpoint(String nodeName);
}
