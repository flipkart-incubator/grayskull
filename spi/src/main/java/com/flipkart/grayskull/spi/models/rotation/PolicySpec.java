package com.flipkart.grayskull.spi.models.rotation;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The spec part of a rotation policy. It holds the schedule.
 */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class PolicySpec {
    private Schedule schedule;
}
