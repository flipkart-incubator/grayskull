package com.flipkart.grayskull.spi;

import com.flipkart.grayskull.spi.models.SightingEvent;

/**
 * Records which workload read which version of a secret. Called on the request path, so an
 * implementation must be cheap and must never throw: a failure to record never fails a read.
 */
public interface SightingRecorder {
    void record(SightingEvent event);
}
