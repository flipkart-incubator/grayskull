package com.flipkart.grayskull.service.impl;

import com.flipkart.grayskull.configuration.properties.ReadOnlyAppProperties;
import com.flipkart.grayskull.configuration.properties.RotationPolicyProperties;
import com.flipkart.grayskull.service.interfaces.RotationPolicyService;
import com.flipkart.grayskull.spi.RotationPolicySupport;
import com.flipkart.grayskull.spi.models.rotation.RotationPolicy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

/**
 * Inserts the GLOBAL policies from {@link RotationPolicySupport#globalDefaults()} that are missing. Existing GLOBAL
 * policies are never overwritten, so changes made by superadmins through the API survive restarts. Safe to run on
 * many instances at once: a concurrent insert of the same policy is rejected by the unique index and skipped.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class RotationPolicySeeder implements ApplicationRunner {

    private final RotationPolicySupport rotationPolicySupport;
    private final RotationPolicyService rotationPolicyService;
    private final RotationPolicyProperties properties;
    private final ReadOnlyAppProperties readOnlyAppProperties;

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.isSeedGlobalDefaults() || readOnlyAppProperties.isEnabled()) {
            return;
        }
        for (RotationPolicy policy : rotationPolicySupport.globalDefaults()) {
            try {
                if (rotationPolicyService.seedGlobalPolicy(policy)) {
                    log.info("Seeded GLOBAL rotation policy {}", policy.getPolicyId());
                }
            } catch (DuplicateKeyException e) {
                log.debug("GLOBAL rotation policy {} was seeded by another instance", policy.getPolicyId());
            } catch (RuntimeException e) {
                log.error("Failed to seed GLOBAL rotation policy {}", policy.getPolicyId(), e);
            }
        }
    }
}
