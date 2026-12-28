package com.flipkart.grayskull.spimpl.telemetry;

import com.flipkart.grayskull.spi.SightingRecorder;
import com.flipkart.grayskull.spi.models.SightingEvent;

/** Used when no module provides a recorder. */
public class NoOpSightingRecorder implements SightingRecorder {
    @Override
    public void record(SightingEvent event) {
    }
}
