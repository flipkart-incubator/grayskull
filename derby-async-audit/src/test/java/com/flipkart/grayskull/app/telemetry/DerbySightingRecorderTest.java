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
import java.sql.Statement;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DerbySightingRecorderTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private Connection connection;
    private DerbySightingRecorder recorder;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:derby:memory:rec-" + UUID.randomUUID() + ";create=true");
        recorder = new DerbySightingRecorder(connection, objectMapper, meterRegistry);
        recorder.init();
        recorder.init();
    }

    private static SightingEvent event(int version) {
        return SightingEvent.builder().caller(SightingEvent.Caller.SDK_POD).projectId("p")
                .secretName("s").version(version).cluster("c").ns("n").kind("Deployment").name("app")
                .principal("sdk-app").host("10.0.0.1").timestamp(1_000).build();
    }

    private int rows() throws SQLException {
        try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM access_events")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    @Test
    void recordInsertsTheEventAsJson() throws Exception {
        recorder.record(event(7));

        try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery("SELECT event FROM access_events")) {
            assertTrue(rs.next());
            SightingEvent stored = objectMapper.readValue(rs.getString(1), SightingEvent.class);
            assertEquals(7, stored.getVersion());
            assertEquals("app", stored.getName());
        }
    }

    @Test
    void everyHeartbeatIsRecorded() throws Exception {
        recorder.record(event(7));
        recorder.record(event(7));
        assertEquals(2, rows());
    }

    @Test
    void recordAllInsertsEveryEventInOneCall() throws Exception {
        recorder.recordAll(List.of(event(1), event(2), event(3)));
        assertEquals(3, rows());
    }

    @Test
    void aBatchThatCannotBeSerializedInsertsNothingAndKeepsAutocommit() throws Exception {
        ObjectMapper failing = mock(ObjectMapper.class);
        when(failing.writeValueAsString(any())).thenReturn("{}").thenThrow(new IllegalStateException("boom"));
        DerbySightingRecorder flaky = new DerbySightingRecorder(connection, failing, meterRegistry);

        assertDoesNotThrow(() -> flaky.recordAll(List.of(event(1), event(2))));

        assertEquals(0, rows());
        assertTrue(connection.getAutoCommit());
        assertEquals(1.0, meterRegistry.counter(DerbySightingRecorder.ERROR_METRIC, "exception", "IllegalStateException").count());
    }

    @Test
    void aFailureIsCountedNeverThrown() throws Exception {
        connection.close();
        assertDoesNotThrow(() -> recorder.record(event(7)));
        assertEquals(1.0, meterRegistry.counter(DerbySightingRecorder.ERROR_METRIC, "exception", "SQLNonTransientConnectionException").count());
    }
}
