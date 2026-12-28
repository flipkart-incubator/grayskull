package com.flipkart.grayskull.app.telemetry;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flipkart.grayskull.app.audit.AuditProperties;
import com.flipkart.grayskull.spi.SightingRecorder;
import com.flipkart.grayskull.spi.models.SightingEvent;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/** Inserts events into the local Derby {@code access_events} table; never throws and never waits on MongoDB. */
@Slf4j
public class DerbySightingRecorder implements SightingRecorder {

    static final String ERROR_METRIC = "sighting-record-error";
    private static final String TABLE_ALREADY_EXISTS = "X0Y32";

    private final Connection connection;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;

    public DerbySightingRecorder(AuditProperties auditProperties, ObjectMapper objectMapper,
                                 MeterRegistry meterRegistry) throws SQLException {
        this(DriverManager.getConnection(auditProperties.getDerbyUrl()), objectMapper, meterRegistry);
    }

    DerbySightingRecorder(Connection connection, ObjectMapper objectMapper, MeterRegistry meterRegistry) {
        this.connection = connection;
        this.objectMapper = objectMapper;
        this.meterRegistry = meterRegistry;
    }

    @PostConstruct
    public void init() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE access_events (id BIGINT PRIMARY KEY GENERATED ALWAYS AS IDENTITY "
                    + "(START WITH 1, INCREMENT BY 1), event LONG VARCHAR)");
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

    @Override
    public void record(SightingEvent event) {
        recordAll(List.of(event));
    }

    /** One transaction for the whole list; synchronized because the connection is shared by request threads. */
    @Override
    public synchronized void recordAll(List<SightingEvent> events) {
        try (PreparedStatement statement = connection.prepareStatement("INSERT INTO access_events (event) VALUES (?)")) {
            for (SightingEvent event : events) {
                statement.setString(1, objectMapper.writeValueAsString(event));
                statement.addBatch();
            }
            connection.setAutoCommit(false);
            statement.executeBatch();
            connection.commit();
        } catch (Exception e) {
            rollback();
            log.error("Failed to record sightings", e);
            meterRegistry.counter(ERROR_METRIC, "exception", e.getClass().getSimpleName()).increment();
        } finally {
            restoreAutoCommit();
        }
    }

    private void rollback() {
        try {
            connection.rollback();
        } catch (SQLException e) {
            log.warn("Rollback failed", e);
        }
    }

    private void restoreAutoCommit() {
        try {
            connection.setAutoCommit(true);
        } catch (SQLException e) {
            log.warn("Could not restore autocommit", e);
        }
    }
}
