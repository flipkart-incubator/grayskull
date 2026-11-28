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

/**
 * A rule set that governs rotation and revocation of secrets. It supplies values (lifetime, when to rotate, when to
 * revoke, when to notify) to the rotation state machine.
 * <p>
 * A GLOBAL policy per secret type and metadata sets the default of every field. PROJECT and SECRET policies override
 * any field; a null field is inherited from the layer above.
 * <p>
 * This is a plain POJO contract that the server module implements with framework-specific annotations.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
public class RotationPolicy {

    /**
     * Unique id of the policy.
     */
    private String policyId;

    /**
     * Starts at 1 and goes up by one on every change, soft delete included. Used for optimistic concurrency control.
     */
    private Long version;

    private PolicyScope scope;

    /**
     * Secret type the policy applies to. Required at every scope. Valid values are decided by
     * {@link com.flipkart.grayskull.spi.RotationPolicySupport}.
     */
    private String secretType;

    /**
     * Secret metadata the policy matches on, e.g. {"environment": "PROD"}. Required at every scope.
     */
    private Map<String, String> metadata;

    /**
     * Required for PROJECT and SECRET, null for GLOBAL.
     */
    private String project;

    /**
     * Names of the secrets a SECRET policy applies to. Required for SECRET, null otherwise.
     */
    private List<String> secretName;

    private PolicyState state;

    private PolicySpec spec;

    private RevokeConfig revoke;

    private NotifyConfig notify;

    private Instant createdAt;

    private String createdBy;

    private Instant updatedAt;

    private String updatedBy;

    /**
     * Set on soft delete.
     */
    private Instant deletedAt;

    /**
     * Set on soft delete.
     */
    private String deletedBy;
}
