package com.flipkart.grayskull.spi.models.rotation;

import com.flipkart.grayskull.spi.models.enums.PolicyScope;
import com.flipkart.grayskull.spi.models.enums.PolicyState;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Rotation and revocation settings for secrets of a type and metadata, at GLOBAL, PROJECT or SECRET scope. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
public class RotationPolicy {

    private String policyId;

    /** Starts at 1 and goes up on every change, including soft delete. */
    private Long version;

    private PolicyScope scope;

    /** Secret type; valid values come from RotationPolicySupport. */
    private String secretType;

    /** Secret metadata to match, e.g. {"environment": "PROD"}. */
    private Map<String, String> metadata;

    /** Null for GLOBAL. */
    private String project;

    /** Secrets a SECRET policy applies to. */
    private List<String> secretName;

    private PolicyState state;

    private PolicySpec spec;

    private RevokeConfig revoke;

    private NotifyConfig notify;

    private Instant createdAt;

    private String createdBy;

    private Instant updatedAt;

    private String updatedBy;

    /** Set on soft delete. */
    private Instant deletedAt;

    private String deletedBy;
}
