package com.flipkart.grayskull.spi;

import java.util.Map;

/**
 * Interface for doing the metadata validation during secret creation.
 * By-default a single validator is provided which checks for rotation and revocation urls for non-SELF providers.
 * More validators can be added by implementing this interface.
 * Implementations of this interface should throw a ResponseStatusException with HttpStatus.BAD_REQUEST if the metadata is invalid
 */
public interface MetadataValidator {
    /**
     * Validates the metadata of a secret.
     *
     * @param provider the secret provider
     * @param metadata the metadata of the secret
     * @throws ResponseStatusException with HttpStatus.BAD_REQUEST if the metadata is invalid
     */
    void validateMetadata(String provider, Map<String, Object> metadata);

    /**
     * Validates the metadata of an existing secret when its providerMeta is updated.
     * The default implementation validates the merged map the same way as on creation.
     * Override to enforce update-only rules such as immutable keys.
     *
     * @param provider the secret provider
     * @param existing the providerMeta currently stored for the secret (never null)
     * @param updated  the merged providerMeta that will be stored if validation passes
     * @throws ResponseStatusException with HttpStatus.BAD_REQUEST if the update is invalid
     */
    default void validateMetadataUpdate(String provider, Map<String, Object> existing, Map<String, Object> updated) {
        validateMetadata(provider, updated);
    }
}
