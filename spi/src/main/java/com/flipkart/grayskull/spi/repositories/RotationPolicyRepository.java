package com.flipkart.grayskull.spi.repositories;

import com.flipkart.grayskull.spi.models.enums.PolicyScope;
import com.flipkart.grayskull.spi.models.enums.PolicyState;
import com.flipkart.grayskull.spi.models.rotation.RotationPolicy;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Storage for rotation policies. Implementations must enforce that there is at most one policy, in any state, per
 * (scope, secretType, metadata, project, secretName).
 */
public interface RotationPolicyRepository {

    /**
     * Inserts a new policy.
     *
     * @throws RuntimeException (a {@code DuplicateKeyException} in the default implementation) if a policy already
     *                          exists with the same key
     */
    RotationPolicy insert(RotationPolicy policy);

    Optional<RotationPolicy> findById(String policyId);

    /**
     * Finds policies matching all the non-null filters. {@code metadata} matches on each given key and value;
     * {@code project} matches the policies of that project and all GLOBAL policies, which apply to every project;
     * {@code secretName} matches policies whose secret names contain it.
     */
    List<RotationPolicy> find(PolicyScope scope, String secretType, Map<String, String> metadata, String project,
                              String secretName, PolicyState state);

    /**
     * Finds the ACTIVE policies that can apply to secrets of the given type in the given project: all GLOBAL policies
     * of the type plus the PROJECT and SECRET policies of the type in the project.
     */
    List<RotationPolicy> findActiveCandidates(String secretType, String project);

    /**
     * Replaces the stored policy only if its version still equals {@code expectedVersion}.
     *
     * @throws RuntimeException (an {@code OptimisticLockingFailureException} in the default implementation) if the
     *                          stored version differs or the policy is gone
     */
    RotationPolicy replace(RotationPolicy policy, long expectedVersion);

    /**
     * Removes the policy only if it is DISABLED and its version still equals {@code expectedVersion}.
     *
     * @throws RuntimeException (an {@code OptimisticLockingFailureException} in the default implementation) if nothing
     *                          was removed
     */
    void deleteDisabled(String policyId, long expectedVersion);
}
