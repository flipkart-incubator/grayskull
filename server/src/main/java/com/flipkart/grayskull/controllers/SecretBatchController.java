package com.flipkart.grayskull.controllers;

import com.flipkart.grayskull.audit.AuditAction;
import com.flipkart.grayskull.audit.AuditIds;
import com.flipkart.grayskull.audit.ReadAuditLogger;
import com.flipkart.grayskull.models.dto.request.BatchGetSecretsRequest;
import com.flipkart.grayskull.models.dto.response.BatchGetSecretsResponse;
import com.flipkart.grayskull.models.dto.response.BatchSecretItem;
import com.flipkart.grayskull.models.dto.response.ResponseTemplate;
import com.flipkart.grayskull.service.interfaces.SecretService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/v1/secrets")
@RequiredArgsConstructor
@Validated
public class SecretBatchController {

    private final SecretService secretService;
    private final ReadAuditLogger readAuditLogger;

    @Operation(summary = "Returns current values for secrets whose versions have changed since the caller's last known versions.")
    @PostMapping("/batch")
    @PreAuthorize("@grayskullSecurity.hasPermissionForSecrets(#request.secrets, 'secrets.read.value')")
    public ResponseTemplate<BatchGetSecretsResponse> batchGetSecrets(
            @Valid @RequestBody BatchGetSecretsRequest request) {

        BatchGetSecretsResponse response = secretService.batchGetSecrets(request.getSecrets());

        if (!response.getUpdatedSecrets().isEmpty()) {
            logAudit(response);
        }

        return ResponseTemplate.success(response, "Success");
    }

    private void logAudit(BatchGetSecretsResponse response) {
        for (BatchSecretItem secret : response.getUpdatedSecrets()) {
            readAuditLogger.log(AuditIds.forSecret(secret.getProjectId(), secret.getSecretName()), AuditAction.BATCH_GET_SECRETS,
                    secret.getProjectId(), secret.getSecretName(), secret.getDataVersion(), secret.getPublicPart());
        }
    }
}
