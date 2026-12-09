package com.flipkart.grayskull.spimpl.rotation;

import com.flipkart.grayskull.spi.RotationPolicySupport;
import com.flipkart.grayskull.spi.models.Secret;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Default support: type and metadata come from providerMeta; deployments override it with a @Primary bean. */
@Component
public class DefaultRotationPolicySupport implements RotationPolicySupport {

    public static final String SECRET_TYPE_KEY = "type";

    @Override
    public void validateKey(String secretType, Map<String, String> metadata) {
        if (secretType == null || secretType.isBlank()) {
            throw new IllegalArgumentException("secret_type is required");
        }
        if (metadata == null || metadata.isEmpty()) {
            throw new IllegalArgumentException("metadata is required");
        }
    }

    @Override
    public Optional<String> secretTypeOf(Secret secret) {
        return Optional.ofNullable(secret.getProviderMeta())
                .map(meta -> meta.get(SECRET_TYPE_KEY))
                .filter(String.class::isInstance)
                .map(String.class::cast);
    }

    @Override
    public Map<String, String> metadataOf(Secret secret) {
        Map<String, String> metadata = new HashMap<>();
        if (secret.getProviderMeta() != null) {
            secret.getProviderMeta().forEach((key, value) -> {
                if (value instanceof String || value instanceof Number || value instanceof Boolean) {
                    metadata.put(key, value.toString());
                }
            });
        }
        return metadata;
    }

    @Override
    public Map<String, String> providerMetaFilter(String secretType, Map<String, String> policyMetadata) {
        Map<String, String> filter = new HashMap<>();
        if (policyMetadata != null) {
            filter.putAll(policyMetadata);
        }
        filter.put(SECRET_TYPE_KEY, secretType);
        return filter;
    }
}
