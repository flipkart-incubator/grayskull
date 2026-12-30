package com.flipkart.grayskull.models.dto.request;

import jakarta.validation.constraints.NotEmpty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * Request to update a secret's provider metadata.
 * Uses JSON merge-patch semantics: a present key is set or overwritten, a {@code null} value removes the key,
 * and absent keys are left unchanged.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class UpdateProviderMetaRequest {

    @NotEmpty
    private Map<String, Object> providerMeta;
}
