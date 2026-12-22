package com.flipkart.grayskull.service.impl;

import com.flipkart.grayskull.models.dto.request.UpdateProviderMetaRequest;
import com.flipkart.grayskull.models.dto.request.UpgradeSecretDataRequest;
import com.flipkart.grayskull.models.dto.response.UpgradeSecretDataResponse;
import com.flipkart.grayskull.service.interfaces.SecretService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/**
 * Orchestrates "new version + metadata change" as one unit of work. The two {@link SecretService} calls keep their
 * own logic and audit entries; this bean only makes them share one transaction (they are invoked through the Spring
 * proxy), so a failure in either rolls back both.
 */
@Service
@RequiredArgsConstructor
public class SecretUpgradeFacade {

    private final SecretService secretService;

    /**
     * Upgrades the secret data and, when the request carries providerMeta, applies it afterwards. The upgrade runs
     * first so that metadata validation sees the new version's public part.
     */
    @Transactional
    public UpgradeSecretDataResponse upgrade(String projectId, String secretName, UpgradeSecretDataRequest request) {
        UpgradeSecretDataResponse response = secretService.upgradeSecretData(projectId, secretName, request);
        Map<String, Object> providerMeta = request.getProviderMeta();
        if (providerMeta != null && !providerMeta.isEmpty()) {
            secretService.updateProviderMeta(projectId, secretName, new UpdateProviderMetaRequest(providerMeta));
        }
        return response;
    }
}
