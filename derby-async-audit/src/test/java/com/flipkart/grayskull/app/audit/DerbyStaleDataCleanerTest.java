package com.flipkart.grayskull.app.audit;

import com.flipkart.grayskull.spi.AuditFlushStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DerbyStaleDataCleanerTest {

    private final AuditFlushStore auditFlushStore = mock();
    private final io.micrometer.core.instrument.simple.SimpleMeterRegistry meterRegistry = new io.micrometer.core.instrument.simple.SimpleMeterRegistry();

    private final AuditProperties auditProperties = new AuditProperties();

    private final DerbyStaleDataCleaner derbyStaleDataCleaner = new DerbyStaleDataCleaner(auditFlushStore, auditProperties, meterRegistry);

    private final String testNodeName = "test-node";
    private Path testDerbyFolder = null;
    private final Duration testStalenessDuration = Duration.ofDays(1);

    @BeforeEach
    void setUp() throws IOException {
        testDerbyFolder = Files.createTempDirectory("derby");
        auditProperties.setNodeName(testNodeName);
        auditProperties.setDerbyDirectory(testDerbyFolder.toString());
        auditProperties.setStalenessDuration(testStalenessDuration);
    }

    @Test
    void cleanStaleData_WhenNoCheckpointExists_ShouldNotDeleteAnything() throws IOException {
        // Arrange
        when(auditFlushStore.lastCheckpointUpdate(testNodeName)).thenReturn(Optional.empty());

        // Act
        derbyStaleDataCleaner.cleanStaleData();

        // Assert
        verify(auditFlushStore, never()).deleteCheckpoint(anyString());
        assertTrue(Files.exists(testDerbyFolder));
    }

    @Test
    void cleanStaleData_WhenStalenessDurationIsZero_ShouldNotDeleteAnything() throws IOException {
        // Arrange
        when(auditFlushStore.lastCheckpointUpdate(testNodeName)).thenReturn(Optional.of(Instant.now().minus(Duration.ofDays(2))));
        auditProperties.setStalenessDuration(Duration.ZERO);

        // Act
        derbyStaleDataCleaner.cleanStaleData();

        // Assert
        verify(auditFlushStore, never()).deleteCheckpoint(anyString());
        assertTrue(Files.exists(testDerbyFolder));
    }

    @Test
    void cleanStaleData_WhenCheckpointIsNotStale_ShouldNotDeleteAnything() throws IOException {
        // Arrange
        when(auditFlushStore.lastCheckpointUpdate(testNodeName)).thenReturn(Optional.of(Instant.now().minus(Duration.ofHours(12)))); // Within staleness duration

        // Act
        derbyStaleDataCleaner.cleanStaleData();

        // Assert
        verify(auditFlushStore, never()).deleteCheckpoint(anyString());
        assertTrue(Files.exists(testDerbyFolder));
    }

    @Test
    void cleanStaleData_WhenCheckpointIsStale_ShouldDeleteCheckpointAndDerbyFolder() throws IOException {
        // Arrange
        when(auditFlushStore.lastCheckpointUpdate(testNodeName)).thenReturn(Optional.of(Instant.now().minus(Duration.ofDays(2)))); // Older than staleness duration


        // Act
        derbyStaleDataCleaner.cleanStaleData();

        // Assert
        verify(auditFlushStore).deleteCheckpoint(testNodeName);
        assertFalse(Files.exists(testDerbyFolder));

    }

    @Test
    void cleanStaleData_WhenTheAuditStoreIsDown_SkipsTheCheckAndKeepsTheBuffer() throws IOException {
        when(auditFlushStore.lastCheckpointUpdate(testNodeName)).thenThrow(new RuntimeException("MySQL unreachable"));

        derbyStaleDataCleaner.cleanStaleData();

        assertTrue(Files.exists(testDerbyFolder));
        assertEquals(1, meterRegistry.counter("audit-log-error", "action", "stale-check", "exception", "RuntimeException").count());
    }

    @Test
    void cleanStaleData_WhenTheCheckpointCannotBeDeleted_KeepsTheBuffer() throws IOException {
        when(auditFlushStore.lastCheckpointUpdate(testNodeName)).thenReturn(Optional.of(Instant.now().minus(testStalenessDuration.multipliedBy(2))));
        doThrow(new RuntimeException("MySQL unreachable")).when(auditFlushStore).deleteCheckpoint(testNodeName);

        derbyStaleDataCleaner.cleanStaleData();

        // deleting the buffer while the stale checkpoint stays would let the next start delete newer entries too
        assertTrue(Files.exists(testDerbyFolder));
    }
}
