package com.flipkart.grayskull.spimpl.telemetry;

import com.flipkart.grayskull.spi.SightingRecorder;
import com.flipkart.grayskull.spi.models.SightingEvent;

/** Default when no module provides a recorder: sightings are not recorded. */
public class NoOpSightingRecorder implements SightingRecorder {
    @Override
    public void record(SightingEvent event) {
        // intentionally empty
    }
}
