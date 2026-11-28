package com.flipkart.grayskull.models.dto.rotation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * A rotation policy as returned by the API. {@code affected_secrets} is only set on update and soft delete of
 * PROJECT and SECRET policies.
 */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"policy_id", "version", "created_at", "created_by", "updated_at", "updated_by", "scope",
        "secret_type", "metadata", "project", "secret_name", "state", "deleted_at", "deleted_by", "spec", "revoke",
        "notify", "affected_secrets", "affected_secrets_truncated"})
public class RotationPolicyResponse {
    private String policyId;
    private Long version;
    private Instant createdAt;
    private String createdBy;
    private Instant updatedAt;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String updatedBy;
    private String scope;
    private String secretType;
    private Map<String, String> metadata;
    private String project;
    private List<String> secretName;
    private String state;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant deletedAt;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String deletedBy;
    private PolicySpecDto spec;
    private RevokeConfigDto revoke;
    private NotifyConfigDto notify;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private List<AffectedSecret> affectedSecrets;
    /**
     * True when there were more affected secrets than the response lists.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean affectedSecretsTruncated;
}
