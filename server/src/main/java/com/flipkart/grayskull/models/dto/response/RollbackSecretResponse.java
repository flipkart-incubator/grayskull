package com.flipkart.grayskull.models.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Response after rolling a secret back to an older data version. Never carries secret values.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RollbackSecretResponse {

    private String secretName;

    /**
     * The data version that was current before the rollback.
     */
    private int previousVersion;

    /**
     * The data version that is current after the rollback.
     */
    private int currentVersion;
}
