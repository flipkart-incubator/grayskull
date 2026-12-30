package com.flipkart.grayskull.app.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flipkart.grayskull.spi.AsyncAuditLogger;
import com.flipkart.grayskull.spi.AuditFlushStore;
import com.flipkart.grayskull.spi.models.AuditEntry;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;

@Slf4j
public class DerbyAsyncAuditLogger implements AsyncAuditLogger {
    public static final String AUDIT_ERROR_METRIC = "audit-log-error";
    public static final String ACTION_TAG = "action";
    public static final String EXCEPTION_TAG = "exception";
    private static final String TABLE_ALREADY_EXISTS = "X0Y32";

    private final AuditProperties auditProperties;
    private final Connection connection;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;
    private final AuditFlushStore auditFlushStore;
    /** Highest buffer row id already stored; kept here, so a flush never asks the audit store where it stopped. */
    private long flushedUpTo;

    public DerbyAsyncAuditLogger(AuditProperties auditProperties, ObjectMapper objectMapper, MeterRegistry meterRegistry, AuditFlushStore auditFlushStore) throws SQLException {
        this.connection = DriverManager.getConnection(auditProperties.getDerbyUrl());
        this.auditProperties = auditProperties;
        this.objectMapper = objectMapper;
        this.meterRegistry = meterRegistry;
        this.auditFlushStore = auditFlushStore;
    }

    @PostConstruct
    public void init() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE audits (id BIGINT PRIMARY KEY GENERATED ALWAYS AS IDENTITY(START WITH 1, INCREMENT BY 1), event LONG VARCHAR)");
        } catch (SQLException e) {
            if (!TABLE_ALREADY_EXISTS.equals(e.getSQLState())) {
                throw e;
            }
        }
    }

    @PreDestroy
    public void cleanup() throws SQLException {
        connection.close();
    }

    /**
     * Buffers a read audit. The audit id it was created with is stored with it, so every later flush of this
     * row sends the same id and the audit store skips the copies it already has.
     */
    @Override
    public void log(AuditEntry auditEntry) {
        try (PreparedStatement statement = connection.prepareStatement("INSERT INTO audits (event) VALUES (?)")) {
            String eventString = objectMapper.writeValueAsString(auditEntry);
            statement.setString(1, eventString);
            statement.execute();
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize audit entry", e);
            meterRegistry.counter(AUDIT_ERROR_METRIC, ACTION_TAG, "serialize", EXCEPTION_TAG, "JsonProcessingException").increment();
        } catch (SQLException e) {
            log.error("Failed to log audit entry", e);
            meterRegistry.counter(AUDIT_ERROR_METRIC, ACTION_TAG, "log", EXCEPTION_TAG, "SQLException").increment();
        }
    }

    /**
     * Flushes one batch of buffered entries to the {@link AuditFlushStore}. The store saves the entries and the
     * node checkpoint atomically; the rows are deleted from Derby only after that succeeds, so a crash in between
     * only re-sends rows, which the store skips as duplicates. This pod never needs MySQL to start or to know where
     * it stopped: it resumes from its own position, and after a restart it re-sends whatever is still buffered.
     *
     * @return number of entries flushed; 0 when the buffer is empty
     */
    public int commitBatchToDb() throws SQLException, JsonProcessingException {
        String nodeName = auditProperties.getNodeName();
        long maxId = flushedUpTo;
        log.info("fetching {} audit entries after buffer row {}", auditProperties.getBatchSize(), maxId);
        List<AuditEntry> auditEntries = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("SELECT id, event FROM audits WHERE id > ? ORDER BY id FETCH FIRST ? ROWS ONLY")) {
            statement.setLong(1, maxId);
            statement.setInt(2, auditProperties.getBatchSize());
            statement.execute();
            ResultSet resultSet = statement.getResultSet();
            while (resultSet.next()) {
                maxId = resultSet.getLong(1);
                String eventSting = resultSet.getString(2);
                AuditEntry auditEntry = objectMapper.readValue(eventSting, AuditEntry.class);
                if (auditEntry.getId() == null) {
                    // buffered before audits carried an id: the store derives a stable id from this
                    auditEntry.getMetadata().put(AuditFlushStore.LOG_ID_KEY, nodeName + "." + maxId + "." + auditEntry.getTimestamp());
                }
                auditEntries.add(auditEntry);
            }
        }
        log.info("found {} entries. storing them to db. buffer position is {}", auditEntries.size(), maxId);
        if (!auditEntries.isEmpty()) {
            auditFlushStore.commitBatch(nodeName, auditEntries, maxId);
            flushedUpTo = maxId;
            try (PreparedStatement statement = connection.prepareStatement("DELETE FROM audits WHERE id <= ?")) {
                statement.setLong(1, maxId);
                statement.execute();
            }
        }
        return auditEntries.size();
    }
}
