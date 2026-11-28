package com.flipkart.grayskull.service.utils;

import com.flipkart.grayskull.models.dto.rotation.EffectiveRotationPolicy;
import com.flipkart.grayskull.spi.RotationPolicySupport;
import com.flipkart.grayskull.spi.models.enums.PolicyScope;
import com.flipkart.grayskull.spi.models.enums.PolicyState;
import com.flipkart.grayskull.spi.models.rotation.RotationPolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.flipkart.grayskull.exception.ErrorCodeException.invalidValue;
import static com.flipkart.grayskull.models.dto.rotation.EffectiveRotationPolicy.*;

/**
 * Request and value checks for rotation policies. Every failure is a 400 INVALID_VALUE.
 */
@Component
@RequiredArgsConstructor
public class RotationPolicyValidator {

    private final RotationPolicySupport rotationPolicySupport;

    public PolicyScope parseScope(String scope) {
        return parseEnum(PolicyScope.class, scope, "scope");
    }

    public PolicyState parseState(String state) {
        return parseEnum(PolicyState.class, state, "state");
    }

    /**
     * Checks the fields that identify a policy: scope, secret type, metadata, project and secret names.
     */
    public void validateKey(PolicyScope scope, String secretType, Map<String, String> metadata, String project,
                            List<String> secretNames) {
        if (isBlank(secretType)) {
            throw invalidValue("secret_type is required");
        }
        if (metadata == null || metadata.isEmpty()) {
            throw invalidValue("metadata is required");
        }
        metadata.forEach((key, value) -> {
            if (isBlank(key) || key.contains(".") || key.startsWith("$")) {
                throw invalidValue("metadata key '" + key + "' is not valid");
            }
            if (isBlank(value)) {
                throw invalidValue("metadata value for '" + key + "' must not be blank");
            }
        });
        boolean hasSecretNames = secretNames != null && !secretNames.isEmpty();
        switch (scope) {
            case GLOBAL -> {
                if (project != null) {
                    throw invalidValue("project must be null for GLOBAL policies");
                }
                if (hasSecretNames) {
                    throw invalidValue("secret_name must be null for GLOBAL policies");
                }
            }
            case PROJECT -> {
                if (isBlank(project)) {
                    throw invalidValue("project is required for PROJECT policies");
                }
                if (hasSecretNames) {
                    throw invalidValue("secret_name must be null for PROJECT policies");
                }
            }
            case SECRET -> {
                if (isBlank(project)) {
                    throw invalidValue("project is required for SECRET policies");
                }
                if (!hasSecretNames) {
                    throw invalidValue("secret_name is required for SECRET policies");
                }
                if (secretNames.stream().anyMatch(RotationPolicyValidator::isBlank)) {
                    throw invalidValue("secret_name must not contain blank names");
                }
                if (new HashSet<>(secretNames).size() != secretNames.size()) {
                    throw invalidValue("secret_name must not contain duplicates");
                }
            }
        }
        try {
            rotationPolicySupport.validateKey(secretType, metadata);
        } catch (IllegalArgumentException e) {
            throw invalidValue(e.getMessage());
        }
    }

    /**
     * Checks the ranges of the values the policy itself sets. GLOBAL policies must set every value.
     */
    public void validateFieldValues(RotationPolicy policy, EffectiveRotationPolicy own) {
        checkMin(own.maxLifetimeDays(), 1, MAX_LIFETIME_DAYS);
        checkMin(own.rotateBeforeDays(), 0, ROTATE_BEFORE_DAYS);
        checkMin(own.graceDays(), 0, GRACE_DAYS);
        checkMin(own.preNotifyDays(), 0, PRE_NOTIFY_DAYS);
        checkMin(own.uploadReminder(), 0, UPLOAD_REMINDER);
        if (policy.getScope() == PolicyScope.GLOBAL) {
            List<String> missing = new ArrayList<>();
            addIfNull(missing, own.maxLifetimeDays(), MAX_LIFETIME_DAYS);
            addIfNull(missing, own.rotateBeforeDays(), ROTATE_BEFORE_DAYS);
            addIfNull(missing, own.revokeEnabled(), REVOKE_ENABLED);
            addIfNull(missing, own.graceDays(), GRACE_DAYS);
            addIfNull(missing, own.preNotifyDays(), PRE_NOTIFY_DAYS);
            addIfNull(missing, own.uploadReminder(), UPLOAD_REMINDER);
            if (!missing.isEmpty()) {
                throw invalidValue("GLOBAL policies must set every field, missing: " + missing);
            }
        }
    }

    /**
     * Checks how the values relate to each other once inherited values are filled in.
     */
    public void validateEffective(EffectiveRotationPolicy effective) {
        Integer maxLifetime = effective.maxLifetimeDays();
        Integer rotateBefore = effective.rotateBeforeDays();
        Integer preNotify = effective.preNotifyDays();
        if (maxLifetime != null && rotateBefore != null && rotateBefore >= maxLifetime) {
            throw invalidValue("rotate_before_days (" + rotateBefore + ") must be less than max_lifetime_days ("
                    + maxLifetime + ")");
        }
        if (preNotify != null && rotateBefore != null && preNotify <= rotateBefore) {
            throw invalidValue("pre_notify_days (" + preNotify + ") must be greater than rotate_before_days ("
                    + rotateBefore + ")");
        }
        boolean revokeEnabled = !Boolean.FALSE.equals(effective.revokeEnabled());
        if (revokeEnabled && effective.graceDays() != null && effective.graceDays() < 1) {
            throw invalidValue("grace_days must be at least 1 when revocation is enabled");
        }
    }

    private static void checkMin(Integer value, int min, String field) {
        if (value != null && value < min) {
            throw invalidValue(field + " must be at least " + min);
        }
    }

    private static void addIfNull(List<String> missing, Object value, String field) {
        if (value == null) {
            missing.add(field);
        }
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, String field) {
        if (isBlank(value)) {
            throw invalidValue(field + " is required");
        }
        try {
            return Enum.valueOf(type, value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw invalidValue("unknown " + field + ": " + value);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
