package com.flipkart.grayskull.app.telemetry;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SightingFlushSchedulerTest {

    private final SightingFlusher flusher = mock(SightingFlusher.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final SightingFlushScheduler scheduler = new SightingFlushScheduler(flusher, meters);

    @Test
    void flushesUntilNothingIsLeft() throws Exception {
        when(flusher.flushOnce()).thenReturn(5, 3, 0);
        scheduler.run();
        verify(flusher, times(3)).flushOnce();
    }

    @Test
    void aFailureIsCountedNotThrown() throws Exception {
        when(flusher.flushOnce()).thenThrow(new SQLException("down"));
        scheduler.run();
        assertEquals(1.0, meters.counter(SightingFlusher.FLUSH_ERROR_METRIC, "exception", "SQLException").count());
    }
}
