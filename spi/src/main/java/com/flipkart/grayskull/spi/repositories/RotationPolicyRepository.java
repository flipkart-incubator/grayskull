package com.flipkart.grayskull.spi.repositories;

import com.flipkart.grayskull.spi.models.enums.PolicyScope;
import com.flipkart.grayskull.spi.models.enums.PolicyState;
import com.flipkart.grayskull.spi.models.rotation.RotationPolicy;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Storage for rotation policies; at most one policy per (scope, type, metadata, project, secret names). */
public interface RotationPolicyRepository {

    /** Throws if a policy with the same key exists. */
    RotationPolicy insert(RotationPolicy policy);

    Optional<RotationPolicy> findById(String policyId);

    /** Finds by the non-null filters; a project filter also returns GLOBAL policies. */
    List<RotationPolicy> find(PolicyScope scope, String secretType, Map<String, String> metadata, String project,
                              String secretName, PolicyState state);

    /** Same filters as find, one page sorted by policy id. */
    List<RotationPolicy> find(PolicyScope scope, String secretType, Map<String, String> metadata, String project,
                              String secretName, PolicyState state, int offset, int limit);

    /** Number of policies matching the same filters as find. */
    long count(PolicyScope scope, String secretType, Map<String, String> metadata, String project,
               String secretName, PolicyState state);

    /** ACTIVE GLOBAL policies of the type plus the project's PROJECT and SECRET policies. */
    List<RotationPolicy> findActiveCandidates(String secretType, String project);

    /** Replaces only if the stored version equals expectedVersion. */
    RotationPolicy replace(RotationPolicy policy, long expectedVersion);

    /** Deletes only if DISABLED and still at expectedVersion. */
    void deleteDisabled(String policyId, long expectedVersion);
}
