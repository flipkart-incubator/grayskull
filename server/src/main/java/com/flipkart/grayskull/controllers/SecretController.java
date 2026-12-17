package com.flipkart.grayskull.controllers;

import com.flipkart.grayskull.audit.AuditAction;
import com.flipkart.grayskull.audit.AuditConstants;
import com.flipkart.grayskull.spi.AuditMetadataEnhancer;
import com.flipkart.grayskull.audit.utils.RequestUtils;
import com.flipkart.grayskull.models.dto.request.CreateSecretRequest;
import com.flipkart.grayskull.models.dto.request.RollbackSecretRequest;
import com.flipkart.grayskull.models.dto.request.UpdateProviderMetaRequest;
import com.flipkart.grayskull.models.dto.request.UpgradeSecretDataRequest;
import com.flipkart.grayskull.models.dto.response.*;
import com.flipkart.grayskull.spi.MetadataValidator;
import com.flipkart.grayskull.spi.authn.GrayskullAuthentication;
import com.flipkart.grayskull.spi.models.AuditEntry;
import com.flipkart.grayskull.spi.models.enums.LifecycleState;
import com.flipkart.grayskull.service.interfaces.SecretService;
import com.flipkart.grayskull.spi.AsyncAuditLogger;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/v1/projects/{projectId}/secrets")
@RequiredArgsConstructor
@Validated
public class SecretController {

    private final SecretService secretService;
    private final AsyncAuditLogger asyncAuditLogger;
    private final RequestUtils requestUtils;
    private final List<MetadataValidator> metadataValidators;
    private final List<AuditMetadataEnhancer> auditMetadataEnhancers;

    @Operation(summary = "Lists secrets for a given project with pagination. Always returns the latest version of the secret. "
            + "Listing secrets in a state other than ACTIVE (e.g. state=DISABLED) is an Admin API.")
    @GetMapping
    @PreAuthorize("@grayskullSecurity.hasPermission(#projectId, "
            + "#state == T(com.flipkart.grayskull.spi.models.enums.LifecycleState).ACTIVE ? 'secrets.list' : 'secrets.list.disabled')")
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
        Map<String, String> auditMetadata = new HashMap<>();
        auditMetadataEnhancers.stream()
                .map(enhancer -> enhancer.getAdditionalMetadata(request))
                .filter(Objects::nonNull)
                .forEach(auditMetadata::putAll);
        auditMetadata.put("publicPart", response.getPublicPart());
        GrayskullAuthentication authentication = (GrayskullAuthentication) SecurityContextHolder.getContext().getAuthentication();
        String actorName = authentication.getActor();
        String userId = authentication.getName();
        AuditEntry auditEntry = AuditEntry.builder()
                .projectId(projectId)
                .resourceType(AuditConstants.RESOURCE_TYPE_SECRET)
                .resourceName(secretName)
                .resourceVersion(response.getDataVersion())
                .action(AuditAction.READ_SECRET.name())
                .userId(userId)
                .actorId(actorName)
                .ips(requestUtils.getRemoteIPs())
                .metadata(auditMetadata).build();
        asyncAuditLogger.log(auditEntry);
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

    @Operation(summary = "Rolls a secret back to an existing, older data version without creating a new version. "
            + "If targetVersion is omitted, rolls back to the version just before the current one.")
    @PostMapping("/{secretName}/rollback")
    @PreAuthorize("@grayskullSecurity.hasPermission(#projectId, #secretName, 'secrets.rollback')")
    public ResponseTemplate<RollbackSecretResponse> rollbackSecret(
            @PathVariable("projectId") @NotBlank @Size(max = 255) String projectId,
            @PathVariable("secretName") @NotBlank @Size(max = 255) String secretName,
            @Valid @RequestBody(required = false) RollbackSecretRequest request) {
        RollbackSecretResponse response = secretService.rollbackSecret(projectId, secretName, request);
        return ResponseTemplate.success(response, "Successfully rolled back secret.");
    }

    @Operation(summary = "Reactivates a soft-deleted (DISABLED) secret. Its an Admin API.")
    @PostMapping("/{secretName}/reactivate")
    @PreAuthorize("@grayskullSecurity.hasPermission(#projectId, #secretName, 'secrets.reactivate')")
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
        Map<String, String> auditMetadata = new HashMap<>();
        auditMetadataEnhancers.stream()
                .map(enhancer -> enhancer.getAdditionalMetadata(request))
                .filter(Objects::nonNull)
                .forEach(auditMetadata::putAll);
        auditMetadata.put("publicPart", response.getPublicPart());
        GrayskullAuthentication authentication = (GrayskullAuthentication) SecurityContextHolder.getContext().getAuthentication();
        String actorName = authentication.getActor();
        String userId = authentication.getName();
        AuditEntry auditEntry = AuditEntry.builder()
                .projectId(projectId)
                .resourceType(AuditConstants.RESOURCE_TYPE_SECRET)
                .resourceName(secretName)
                .resourceVersion(response.getDataVersion())
                .action(AuditAction.READ_SECRET_VERSION.name())
                .userId(userId)
                .actorId(actorName)
                .ips(requestUtils.getRemoteIPs())
                .metadata(auditMetadata).build();
        asyncAuditLogger.log(auditEntry);
        return ResponseTemplate.success(response, "Successfully retrieved secret version.");
    }
}
