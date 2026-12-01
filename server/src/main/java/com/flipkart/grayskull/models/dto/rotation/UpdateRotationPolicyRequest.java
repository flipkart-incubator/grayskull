package com.flipkart.grayskull.models.dto.rotation;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Body of PATCH; a group that is sent replaces the stored one, and null fields in it are inherited. */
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
