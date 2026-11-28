package com.flipkart.grayskull.models.dto.rotation;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Body of PATCH /v1/rotation-policies/{policyId}.
 * <p>
 * A group (spec, revoke, notify) that is present replaces the stored group as a whole, and null fields inside it
 * mean "inherit". A group that is left out stays as it is. Scope, secret type, metadata, project and secret name
 * cannot be changed. If {@code version} is given it must equal the stored version, otherwise the update fails with
 * 409.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class UpdateRotationPolicyRequest {
    private Long version;
    private PolicySpecDto spec;
    private RevokeConfigDto revoke;
    private NotifyConfigDto notify;
}
