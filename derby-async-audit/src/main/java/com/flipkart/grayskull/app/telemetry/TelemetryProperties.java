package com.flipkart.grayskull.app.telemetry;

import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Settings for recording sightings. The Derby directory and node name come from {@code audit.*}. */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "telemetry.sightings")
public class TelemetryProperties {

    /** Rows read from Derby per flush round. */
    @Min(1)
    private int flushBatchSize = 1000;
}
