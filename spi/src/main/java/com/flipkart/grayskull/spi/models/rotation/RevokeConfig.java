package com.flipkart.grayskull.spi.models.rotation;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Revocation settings of a rotation policy.
 * A null field means the value is inherited from the layer above.
 */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class RevokeConfig {

    /**
     * If false, the old version is retired but never revoked.
     */
    private Boolean enabled;

    /**
     * Days after N+1 activation before revoking N.
     */
    private Integer graceDays;
}
