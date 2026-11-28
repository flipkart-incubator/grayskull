package com.flipkart.grayskull.spi;

import com.flipkart.grayskull.spi.models.Secret;
import com.flipkart.grayskull.spi.models.rotation.RotationPolicy;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Deployment-specific rules for rotation policies. Secret types, valid metadata and the GLOBAL defaults differ per
 * deployment, so they are plugged in here.
 */
public interface RotationPolicySupport {

    /**
     * Checks the secret type and metadata of a policy.
     *
     * @throws IllegalArgumentException with a message for the caller if either is not valid
     */
    void validateKey(String secretType, Map<String, String> metadata);

    /**
     * GLOBAL policies to seed at startup when missing. They are also used during resolution when no GLOBAL policy
     * is stored for a secret type and metadata. Each must have scope GLOBAL, a policy id and every field set.
     */
    List<RotationPolicy> globalDefaults();

    /**
     * The secret type of an existing secret, used to find the policies that apply to it.
     */
    Optional<String> secretTypeOf(Secret secret);

    /**
     * The metadata of an existing secret that policy metadata is matched against.
     */
    Map<String, String> metadataOf(Secret secret);

    /**
     * Provider metadata values a secret must have to be of the given type and match the given policy metadata. Used
     * to look up the secrets a policy applies to in the database rather than in memory.
     */
    Map<String, String> providerMetaFilter(String secretType, Map<String, String> policyMetadata);
}
