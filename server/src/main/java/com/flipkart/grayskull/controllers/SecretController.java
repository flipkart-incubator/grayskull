package com.flipkart.grayskull.controllers;

import com.flipkart.grayskull.audit.AuditAction;
import com.flipkart.grayskull.audit.AuditIds;
import com.flipkart.grayskull.audit.ReadAuditLogger;
import com.flipkart.grayskull.models.dto.request.CreateSecretRequest;
import com.flipkart.grayskull.models.dto.request.RollbackSecretRequest;
import com.flipkart.grayskull.models.dto.request.UpdateProviderMetaRequest;
import com.flipkart.grayskull.models.dto.request.UpgradeSecretDataRequest;
import com.flipkart.grayskull.models.dto.response.*;
import jakarta.servlet.http.HttpServletRequest;
import com.flipkart.grayskull.spi.MetadataValidator;
import com.flipkart.grayskull.spi.models.enums.LifecycleState;
import com.flipkart.grayskull.service.interfaces.SecretService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/v1/projects/{projectId}/secrets")
@RequiredArgsConstructor
@Validated
public class SecretController {

    private final SecretService secretService;
    private final ReadAuditLogger readAuditLogger;
    private final List<MetadataValidator> metadataValidators;

    @Operation(summary = "Lists secrets for a given project with pagination. Always returns the latest version of the secret.")
    @GetMapping
    @PreAuthorize("@grayskullSecurity.hasPermission(#projectId, 'secrets.list')")
    public ResponseTemplate<ListSecretsResponse> listSecrets(
            @PathVariable("projectId") @NotBlank @Size(max = 255) String projectId,
            @RequestParam(name = "state", defaultValue = "ACTIVE") LifecycleState state,
            @RequestParam(name = "offset", defaultValue = "0") @Min(0) int offset,
            @RequestParam(name = "limit", defaultValue = "10") @Min(1) @Max(100) int limit) {
        ListSecretsResponse response = secretService.listSecrets(projectId, state, offset, limit);
        return ResponseTemplate.success(response, "Successfully listed secrets.");
    }

    @Operation(summary = "Creates a new secret for a given project.")
    @PostMapping
    @PreAuthorize("@grayskullSecurity.checkProviderAuthorization(#request.getProvider()) and @grayskullSecurity.hasPermission(#projectId, 'secrets.create')")
    public ResponseTemplate<SecretResponse> createSecret(
            @PathVariable("projectId") @NotBlank @Size(max = 255) String projectId,
            @Valid @RequestBody CreateSecretRequest request) {
        metadataValidators.forEach(plugin -> plugin.validateMetadata(request.getProvider(), request.getProviderMeta()));
        SecretResponse response = secretService.createSecret(projectId, request);
        return ResponseTemplate.success(response, "Successfully created secret.");
    }

    @Operation(summary = "Reads the metadata of a specific secret. Always returns the latest version of the secret.")
    @GetMapping("/{secretName}")
    @PreAuthorize("@grayskullSecurity.hasPermission(#projectId, #secretName, 'secrets.read.metadata')")
    public ResponseTemplate<SecretMetadata> readSecretMetadata(
            @PathVariable("projectId") @NotBlank @Size(max = 255) String projectId,
            @PathVariable("secretName") @NotBlank @Size(max = 255) String secretName) {
        SecretMetadata response = secretService.readSecretMetadata(projectId, secretName);
        return ResponseTemplate.success(response, "Successfully read secret metadata.");
    }

    @Operation(summary = "Reads the value of a specific secret. Always returns the latest version of the secret.")
    @GetMapping("/{secretName}/data")
    @PreAuthorize("@grayskullSecurity.hasPermission(#projectId, #secretName, 'secrets.read.value')")
    public ResponseTemplate<SecretDataResponse> readSecretValue(
            @PathVariable("projectId") @NotBlank @Size(max = 255) String projectId,
            @PathVariable("secretName") @NotBlank @Size(max = 255) String secretName,
            HttpServletRequest request) {
        SecretDataResponse response = secretService.readSecretValue(projectId, secretName);
        readAuditLogger.log(AuditIds.current(), AuditAction.READ_SECRET, projectId, secretName, response.getDataVersion(), response.getPublicPart());
        return ResponseTemplate.success(response, "Successfully read secret value.");
    }

    @Operation(summary = "Upgrades the data of an existing secret, creating a new version.")
    @PostMapping("/{secretName}/data")
    @PreAuthorize("@grayskullSecurity.hasPermission(#projectId, #secretName, 'secrets.update')")
    public ResponseTemplate<UpgradeSecretDataResponse> upgradeSecretData(
            @PathVariable("projectId") @NotBlank @Size(max = 255) String projectId,
            @PathVariable("secretName") @NotBlank @Size(max = 255) String secretName,
            @Valid @RequestBody UpgradeSecretDataRequest request) {
        UpgradeSecretDataResponse response = secretService.upgradeSecretData(projectId, secretName, request);
        return ResponseTemplate.success(response, "Successfully upgraded secret data.");
    }

    @Operation(summary = "Rolls a secret back to any existing data version")
    @PostMapping("/{secretName}/rollback")
    @PreAuthorize("@grayskullSecurity.hasPermission(#projectId, #secretName, 'secrets.rollback')")
    public ResponseTemplate<RollbackSecretResponse> rollbackSecret(
            @PathVariable("projectId") @NotBlank @Size(max = 255) String projectId,
            @PathVariable("secretName") @NotBlank @Size(max = 255) String secretName,
            @Valid @RequestBody RollbackSecretRequest request) {
        RollbackSecretResponse response = secretService.rollbackSecret(projectId, secretName, request);
        return ResponseTemplate.success(response, "Successfully rolled back secret.");
    }

    @Operation(summary = "Reactivates a soft-deleted (DISABLED) secret.")
    @PostMapping("/{secretName}/reactivate")
    @PreAuthorize("@grayskullSecurity.hasPermission(#projectId, #secretName, 'secrets.delete')")
    public ResponseTemplate<SecretMetadata> reactivateSecret(
            @PathVariable("projectId") @NotBlank @Size(max = 255) String projectId,
            @PathVariable("secretName") @NotBlank @Size(max = 255) String secretName) {
        SecretMetadata response = secretService.reactivateSecret(projectId, secretName);
        return ResponseTemplate.success(response, "Successfully reactivated secret.");
    }

    @Operation(summary = "Updates the provider metadata of a secret. Supplied fields are merged into the existing providerMeta; null values remove the key.")
    @PatchMapping("/{secretName}/providerMeta")
    @PreAuthorize("@grayskullSecurity.checkProviderMetaUpdateAuthorization(#projectId, #secretName) and @grayskullSecurity.hasPermission(#projectId, #secretName, 'secrets.update.metadata')")
    public ResponseTemplate<UpdateProviderMetaResponse> updateProviderMeta(
            @PathVariable("projectId") @NotBlank @Size(max = 255) String projectId,
            @PathVariable("secretName") @NotBlank @Size(max = 255) String secretName,
            @Valid @RequestBody UpdateProviderMetaRequest request) {
        UpdateProviderMetaResponse response = secretService.updateProviderMeta(projectId, secretName, request);
        return ResponseTemplate.success(response, "Successfully updated provider metadata.");
    }

    @Operation(summary = "Disables a secret, marking it as soft-deleted. If destroy is true, hard deletes the secret.")
    @DeleteMapping("/{secretName}")
    @PreAuthorize("@grayskullSecurity.hasPermission(#projectId, #secretName, 'secrets.delete')")
    public ResponseTemplate<Void> deleteSecret(@PathVariable("projectId") @NotBlank @Size(max = 255) String projectId,
                                               @PathVariable("secretName") @NotBlank @Size(max = 255) String secretName,
                                               @RequestParam(defaultValue = "false") boolean destroy) {
        if (!destroy) {
            secretService.deleteSecret(projectId, secretName);
            return ResponseTemplate.success("Successfully soft deleted secret.");
        } else {
            secretService.destroySecret(projectId, secretName);
            return ResponseTemplate.success("Successfully hard deleted secret.");
        }
    }

    @Operation(summary = "Retrieves a specific version of a secret's data. Its an Admin API.")
    @GetMapping("/{secretName}/versions/{version}")
    @PreAuthorize("@grayskullSecurity.hasPermission(#projectId, #secretName, 'secrets.read.version')")
    public ResponseTemplate<SecretDataVersionResponse> getSecretDataVersion(
            @PathVariable("projectId") @NotBlank @Size(max = 255) String projectId,
            @PathVariable("secretName") @NotBlank @Size(max = 255) String secretName,
            @PathVariable("version") @Min(1) int version,
            @RequestParam(name = "state", required = false) Optional<LifecycleState> state,
            HttpServletRequest request) {
        SecretDataVersionResponse response = secretService.getSecretDataVersion(projectId, secretName, version, state);
        readAuditLogger.log(AuditIds.current(), AuditAction.READ_SECRET_VERSION, projectId, secretName, response.getDataVersion(), response.getPublicPart());
        return ResponseTemplate.success(response, "Successfully retrieved secret version.");
    }
}
