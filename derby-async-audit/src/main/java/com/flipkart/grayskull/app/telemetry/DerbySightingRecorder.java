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

/**
 * Request path of the telemetry middleware: checks the seen cache, then inserts one row into the local Derby
 * {@code access_events} table. Never throws and never waits on MongoDB; {@link SightingFlusher} moves the rows on.
 */
@Slf4j
public class DerbySightingRecorder implements SightingRecorder {

    static final String ERROR_METRIC = "sighting-record-error";
    private static final String TABLE_ALREADY_EXISTS = "X0Y32";

    private final Connection connection;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;
    private final SeenCache seenCache;

    public DerbySightingRecorder(AuditProperties auditProperties, TelemetryProperties properties,
                                 ObjectMapper objectMapper, MeterRegistry meterRegistry) throws SQLException {
        this(DriverManager.getConnection(auditProperties.getDerbyUrl()), properties, objectMapper, meterRegistry);
    }

    DerbySightingRecorder(Connection connection, TelemetryProperties properties, ObjectMapper objectMapper,
                          MeterRegistry meterRegistry) {
        this.connection = connection;
        this.objectMapper = objectMapper;
        this.meterRegistry = meterRegistry;
        this.seenCache = new SeenCache(properties.getSeenCacheTtl().toNanos(), properties.getSeenCacheMaxSize(),
                System::nanoTime);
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
        try {
            // Only batch is polled on a timer, so only batch items repeat; heartbeat and reads always record.
            if (event.getSource() == SightingEvent.Source.BATCH && !seenCache.shouldRecord(cacheKey(event))) {
                return;
            }
            try (PreparedStatement statement = connection.prepareStatement("INSERT INTO access_events (event) VALUES (?)")) {
                statement.setString(1, objectMapper.writeValueAsString(event));
                statement.execute();
            }
        } catch (Exception e) {
            log.error("Failed to record sighting", e);
            meterRegistry.counter(ERROR_METRIC, "exception", e.getClass().getSimpleName()).increment();
        }
    }

    static String cacheKey(SightingEvent event) {
        return Collapser.callerKey(event) + '|' + event.getProjectId() + '|' + event.getSecretName() + '|' + event.getVersion();
    }
}
