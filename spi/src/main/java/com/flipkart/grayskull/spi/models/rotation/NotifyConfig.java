package com.flipkart.grayskull.spi.models.rotation;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Owner notification settings; null fields are inherited. */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class NotifyConfig {

    /** Days before hard expiry for the first owner alert. */
    private Integer preNotifyDays;

    /** Repeat interval in days for SELF upload reminders; 0 means remind once. */
    private Integer uploadReminder;
}
