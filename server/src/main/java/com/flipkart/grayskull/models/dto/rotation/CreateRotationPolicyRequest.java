package com.flipkart.grayskull.models.dto.rotation;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/** Body of POST /v1/rotation-policies; scope is a String so bad values give INVALID_VALUE. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class CreateRotationPolicyRequest {
    private String scope;
    private String secretType;
    private Map<String, String> metadata;
    private String project;
    @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
    private List<String> secretName;
    private PolicySpecDto spec;
    private RevokeConfigDto revoke;
    private NotifyConfigDto notify;
}
