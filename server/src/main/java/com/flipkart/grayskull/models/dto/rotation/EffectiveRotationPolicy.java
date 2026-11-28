package com.flipkart.grayskull.models.dto.rotation;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import java.util.Map;

/**
 * Policy values that apply to one secret after merging SECRET over PROJECT over GLOBAL. A value is null when no
 * layer sets it.
 *
 * @param sources for every resolved field (dotted path such as {@code spec.schedule.max_lifetime_days}) the id of the
 *                policy it came from
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record EffectiveRotationPolicy(
        Integer maxLifetimeDays,
        Integer rotateBeforeDays,
        Boolean revokeEnabled,
        Integer graceDays,
        Integer preNotifyDays,
        Integer uploadReminder,
        Map<String, String> sources) {

    public static final String MAX_LIFETIME_DAYS = "spec.schedule.max_lifetime_days";
    public static final String ROTATE_BEFORE_DAYS = "spec.schedule.rotate_before_days";
    public static final String REVOKE_ENABLED = "revoke.enabled";
    public static final String GRACE_DAYS = "revoke.grace_days";
    public static final String PRE_NOTIFY_DAYS = "notify.pre_notify_days";
    public static final String UPLOAD_REMINDER = "notify.upload_reminder";
}
