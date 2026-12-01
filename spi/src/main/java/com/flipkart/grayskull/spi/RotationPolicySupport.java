package com.flipkart.grayskull.spi;

import com.flipkart.grayskull.spi.models.Secret;

import java.util.Map;
import java.util.Optional;

/** Deployment-specific rules for rotation policies. */
public interface RotationPolicySupport {

    /** Validates the secret type and metadata; throws IllegalArgumentException if invalid. */
    void validateKey(String secretType, Map<String, String> metadata);

    /** Secret type of a secret. */
    Optional<String> secretTypeOf(Secret secret);

    /** Secret metadata that policy metadata is matched against. */
    Map<String, String> metadataOf(Secret secret);

    /** providerMeta filter for secrets of this type that match the policy metadata. */
    Map<String, String> providerMetaFilter(String secretType, Map<String, String> policyMetadata);
}
