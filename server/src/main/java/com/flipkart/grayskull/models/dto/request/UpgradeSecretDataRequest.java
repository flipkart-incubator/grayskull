package com.flipkart.grayskull.models.dto.request;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.Map;

/**
 * Request to upgrade secret data (create new version).
 * Extends SecretDataBase to inherit publicPart and privatePart fields.
 */
@NoArgsConstructor
@Getter
@Setter
public class UpgradeSecretDataRequest extends SecretDataBase {

    /**
     * Optional provider metadata changes
     */
    private Map<String, Object> providerMeta;

    /**
     * Constructor with public and private parts.
     * 
     * @param publicPart  The new public part (non-sensitive).
     * @param privatePart The new private part (sensitive, masked in audit logs).
     */
    public UpgradeSecretDataRequest(String publicPart, String privatePart) {
        super(publicPart, privatePart);
    }
}
