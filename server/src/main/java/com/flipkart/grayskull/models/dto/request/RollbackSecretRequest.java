package com.flipkart.grayskull.models.dto.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request to roll a secret back to an existing, older data version.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RollbackSecretRequest {

    /**
     * The existing data version to make current. Required; must be lower than the secret's current data version.
     */
    @NotNull
    @Min(1)
    private Integer targetVersion;
}
