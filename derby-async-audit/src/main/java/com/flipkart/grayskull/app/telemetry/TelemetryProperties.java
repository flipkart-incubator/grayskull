package com.flipkart.grayskull.app.telemetry;

import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/** Settings for recording sightings. The Derby directory and node name come from {@code audit.*}. */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "telemetry.sightings")
public class TelemetryProperties {

    /** After this long, the next read of the same (caller, secret, version) is recorded again. */
    private Duration seenCacheTtl = Duration.ofMinutes(5);

    /** Upper bound on cached entries; when full the oldest are evicted. */
    @Min(1)
    private int seenCacheMaxSize = 100_000;

    /** Rows read from Derby per flush round. */
    @Min(1)
    private int flushBatchSize = 1000;
}
