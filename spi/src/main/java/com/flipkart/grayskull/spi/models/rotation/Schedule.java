package com.flipkart.grayskull.spi.models.rotation;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Spec schedule of a rotation policy.
 * A null field means the value is inherited from the layer above.
 */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class Schedule {

    /**
     * Hard expiry cap in days.
     */
    private Integer maxLifetimeDays;

    /**
     * Days before hard expiry to schedule the rotation run.
     */
    private Integer rotateBeforeDays;
}
