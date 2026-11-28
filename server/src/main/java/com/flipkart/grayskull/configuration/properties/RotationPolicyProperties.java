package com.flipkart.grayskull.configuration.properties;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Settings for rotation policies, bound to {@code grayskull.rotation-policy}.
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "grayskull.rotation-policy")
public class RotationPolicyProperties {

    /**
     * Project id written to audit entries of GLOBAL policies, which have no project of their own.
     */
    private String globalProjectId = "global";

    /**
     * Whether to insert missing GLOBAL policies from
     * {@link com.flipkart.grayskull.spi.RotationPolicySupport#globalDefaults()} at startup.
     */
    private boolean seedGlobalDefaults = true;
}
