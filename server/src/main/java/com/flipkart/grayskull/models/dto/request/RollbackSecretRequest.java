package com.flipkart.grayskull.models.dto.request;

import jakarta.validation.constraints.Min;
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
     * The existing data version to make current. Must be lower than the secret's current data version.
     * If omitted, the secret is rolled back to the version just before the current one.
     */
    @Min(1)
    private Integer targetVersion;
}
