package com.flipkart.grayskull.spi.models.rotation;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Owner notification settings of a rotation policy.
 * A null field means the value is inherited from the layer above.
 */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class NotifyConfig {

    /**
     * Days before hard expiry for the first owner alert.
     */
    private Integer preNotifyDays;

    /**
     * Repeat interval in days for SELF upload reminders. 0 means remind once.
     */
    private Integer uploadReminder;
}
