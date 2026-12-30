package com.flipkart.grayskull.spi;

import com.flipkart.grayskull.spi.models.Secret;
import com.flipkart.grayskull.spi.models.SecretData;

import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Interface for doing the metadata validation during secret creation and when a secret's providerMeta is updated
 * (in which case the merged providerMeta is validated).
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
     * Validates a providerMeta update, with access to the secret as stored (its current providerMeta) and to the
     * data version it currently serves. Called after {@link #validateMetadata} on the merged map, before saving.
     * Use it for rules that depend on the previous metadata or on the data, e.g. a type change that requires
     * data the current version doesn't have. The default does nothing.
     *
     * @param secret      the secret before the update; its providerMeta is the old value
     * @param newMetadata the merged providerMeta that will be stored
     * @param currentData lazily loads the data version the secret currently serves; empty if it can't be found
     * @throws ResponseStatusException with HttpStatus.BAD_REQUEST if the update is invalid
     */
    default void validateMetadataUpdate(Secret secret, Map<String, Object> newMetadata,
            Supplier<Optional<SecretData>> currentData) {
    }
}
