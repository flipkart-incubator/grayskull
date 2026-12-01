package com.flipkart.grayskull.service.interfaces;

import com.flipkart.grayskull.models.dto.rotation.CreateRotationPolicyRequest;
import com.flipkart.grayskull.models.dto.rotation.DestroyRotationPolicyResponse;
import com.flipkart.grayskull.models.dto.rotation.EffectiveRotationPolicy;
import com.flipkart.grayskull.models.dto.rotation.ListRotationPoliciesResponse;
import com.flipkart.grayskull.models.dto.rotation.RotationPolicyResponse;
import com.flipkart.grayskull.models.dto.rotation.UpdateRotationPolicyRequest;
import com.flipkart.grayskull.spi.models.Secret;

import java.util.Map;
import java.util.Optional;

public interface RotationPolicyService {

    RotationPolicyResponse createPolicy(CreateRotationPolicyRequest request);

    RotationPolicyResponse getPolicy(String policyId);

    /** Finds policies by the given filters, limited to what the caller may read. */
    ListRotationPoliciesResponse findPolicies(String scope, String secretType, Map<String, String> metadata,
                                              String project, String secretName, String state, int offset, int limit);

    RotationPolicyResponse updatePolicy(String policyId, UpdateRotationPolicyRequest request);

    /** Soft-deletes (DISABLED) a PROJECT or SECRET policy. */
    RotationPolicyResponse disablePolicy(String policyId);

    /** Hard-deletes a DISABLED policy. */
    DestroyRotationPolicyResponse destroyPolicy(String policyId);

    /** Effective policy of a secret; empty if it has no secret type. */
    Optional<EffectiveRotationPolicy> resolveForSecret(Secret secret);

    /** Effective policy of an ACTIVE secret; 404 if it is missing or has no type. */
    EffectiveRotationPolicy getEffectivePolicy(String projectId, String secretName);
}
