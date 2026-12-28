package com.flipkart.grayskull.spimpl.telemetry;

import com.flipkart.grayskull.spi.models.SightingEvent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

class NoOpSightingRecorderTest {

    @Test
    void recordAndRecordAllDoNothing() {
        SightingEvent event = new SightingEvent();
        NoOpSightingRecorder recorder = new NoOpSightingRecorder();
        assertDoesNotThrow(() -> recorder.record(event));
        assertDoesNotThrow(() -> recorder.recordAll(List.of(event, event)));
    }

    @Test
    void recordAllDefaultsToRecordingEachEvent() {
        List<SightingEvent> seen = new ArrayList<>();
        new NoOpSightingRecorder() {
            @Override
            public void record(SightingEvent event) {
                seen.add(event);
            }
        }.recordAll(List.of(new SightingEvent(), new SightingEvent()));
        assertEquals(2, seen.size());
    }
}
