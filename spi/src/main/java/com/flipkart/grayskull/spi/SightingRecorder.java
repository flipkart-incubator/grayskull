package com.flipkart.grayskull.spi;

import com.flipkart.grayskull.spi.models.SightingEvent;

import java.util.List;

/** Records which workload holds which version of a secret; runs on the request path, so it must never throw. */
public interface SightingRecorder {

    void record(SightingEvent event);

    default void recordAll(List<SightingEvent> events) {
        events.forEach(this::record);
    }
}
