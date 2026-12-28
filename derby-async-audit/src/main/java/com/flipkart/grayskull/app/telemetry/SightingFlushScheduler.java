package com.flipkart.grayskull.app.telemetry;

import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;

/** Flushes until no rows are left; a failure leaves the rows in Derby for the next run. */
@Slf4j
@RequiredArgsConstructor
public class SightingFlushScheduler {

    private final SightingFlusher flusher;
    private final MeterRegistry meterRegistry;

    @Scheduled(fixedDelayString = "${telemetry.sightings.flush-interval:30s}")
    public void run() {
        try {
            int flushed;
            do {
                flushed = flusher.flushOnce();
            } while (flushed != 0);
        } catch (Exception e) {
            log.error("Failed to flush sightings", e);
            meterRegistry.counter(SightingFlusher.FLUSH_ERROR_METRIC, "exception", e.getClass().getSimpleName()).increment();
        }
    }
}
