package com.flipkart.grayskull.models.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Map;

/**
 * Response after updating a secret's provider metadata.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class UpdateProviderMetaResponse {

    /**
     * The merged provider metadata now stored for the secret.
     */
    private Map<String, Object> providerMeta;

    /**
     * The new metadata version.
     */
    private int metadataVersion;

    private Instant updatedTime;

    private String updatedBy;
}
