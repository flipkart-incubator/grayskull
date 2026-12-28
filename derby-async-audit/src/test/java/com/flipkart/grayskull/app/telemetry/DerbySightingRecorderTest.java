package com.flipkart.grayskull.app.telemetry;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flipkart.grayskull.spi.models.SightingEvent;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DerbySightingRecorderTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private Connection connection;
    private DerbySightingRecorder recorder;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:derby:memory:rec-" + UUID.randomUUID() + ";create=true");
        recorder = new DerbySightingRecorder(connection, new TelemetryProperties(), objectMapper, meterRegistry);
        recorder.init();
        recorder.init(); // table already exists is fine
    }

    private static SightingEvent event(SightingEvent.Source source, int version) {
        return SightingEvent.builder().source(source).caller(SightingEvent.Caller.SDK_POD).projectId("p")
                .secretName("s").version(version).cluster("c").ns("n").kind("Deployment").name("app")
                .principal("sdk-app").host("10.0.0.1").timestamp(1_000).build();
    }

    private int rows() throws SQLException {
        try (ResultSet rs = connection.createStatement().executeQuery("SELECT COUNT(*) FROM access_events")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    @Test
    void recordInsertsTheEventAsJson() throws Exception {
        recorder.record(event(SightingEvent.Source.HEARTBEAT, 7));

        try (ResultSet rs = connection.createStatement().executeQuery("SELECT event FROM access_events")) {
            assertTrue(rs.next());
            SightingEvent stored = objectMapper.readValue(rs.getString(1), SightingEvent.class);
            assertEquals(7, stored.getVersion());
            assertEquals("app", stored.getName());
        }
    }

    @Test
    void repeatedBatchItemsAreDroppedButANewVersionIsNot() throws Exception {
        recorder.record(event(SightingEvent.Source.BATCH, 7));
        recorder.record(event(SightingEvent.Source.BATCH, 7));
        recorder.record(event(SightingEvent.Source.BATCH, 8));
        assertEquals(2, rows());
    }

    @Test
    void heartbeatsAreNeverDropped() throws Exception {
        recorder.record(event(SightingEvent.Source.HEARTBEAT, 7));
        recorder.record(event(SightingEvent.Source.HEARTBEAT, 7));
        assertEquals(2, rows());
    }

    @Test
    void aFailureIsCountedNeverThrown() throws Exception {
        connection.close();
        assertDoesNotThrow(() -> recorder.record(event(SightingEvent.Source.HEARTBEAT, 7)));
        assertEquals(1.0, meterRegistry.counter(DerbySightingRecorder.ERROR_METRIC, "exception", "SQLNonTransientConnectionException").count());
    }
}
