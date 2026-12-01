package com.flipkart.grayskull.spi.models.rotation;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Rotation schedule; null fields are inherited. */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class Schedule {

    /** Hard expiry cap in days. */
    private Integer maxLifetimeDays;

    /** Days before hard expiry to schedule the rotation run. */
    private Integer rotateBeforeDays;
}
