package com.flipkart.grayskull.service.interfaces;

import com.flipkart.grayskull.models.dto.rotation.CreateRotationPolicyRequest;
import com.flipkart.grayskull.models.dto.rotation.DestroyRotationPolicyResponse;
import com.flipkart.grayskull.models.dto.rotation.EffectiveRotationPolicy;
import com.flipkart.grayskull.models.dto.rotation.RotationPolicyResponse;
import com.flipkart.grayskull.models.dto.rotation.UpdateRotationPolicyRequest;
import com.flipkart.grayskull.spi.models.Secret;
import com.flipkart.grayskull.spi.models.rotation.RotationPolicy;

import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface RotationPolicyService {

    RotationPolicyResponse createPolicy(CreateRotationPolicyRequest request);

    /**
     * @return the ACTIVE policy with this id
     */
    RotationPolicyResponse getPolicy(String policyId);

    /**
     * Finds policies matching all given filters. {@code state} defaults to ACTIVE. Only policies the caller may read
     * are returned.
     */
    List<RotationPolicyResponse> findPolicies(String scope, String secretType, Map<String, String> metadata,
                                              String project, String secretName, String state);

    RotationPolicyResponse updatePolicy(String policyId, UpdateRotationPolicyRequest request);

    /**
     * Soft-deletes (DISABLED) an ACTIVE PROJECT or SECRET policy.
     */
    RotationPolicyResponse disablePolicy(String policyId);

    /**
     * Removes a DISABLED policy.
     */
    DestroyRotationPolicyResponse destroyPolicy(String policyId);

    /**
     * Resolves the policy values that apply to a secret, with the policy each value came from. Empty if the secret
     * type of the secret is not known.
     */
    Optional<EffectiveRotationPolicy> resolveForSecret(Secret secret);

    /**
     * Inserts a GLOBAL policy if no policy exists with its key. Used to seed defaults at startup; no authorization.
     *
     * @return true if the policy was inserted
     */
    boolean seedGlobalPolicy(RotationPolicy policy);
}
