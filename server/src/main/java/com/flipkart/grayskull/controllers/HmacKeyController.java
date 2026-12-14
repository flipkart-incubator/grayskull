package com.flipkart.grayskull.controllers;

import com.flipkart.grayskull.audit.AuditAction;
import com.flipkart.grayskull.audit.AuditConstants;
import com.flipkart.grayskull.audit.utils.RequestUtils;
import com.flipkart.grayskull.configuration.KmsConfig;
import com.flipkart.grayskull.exception.NotFoundException;
import com.flipkart.grayskull.models.dto.response.ResponseTemplate;
import com.flipkart.grayskull.spi.AsyncAuditLogger;
import com.flipkart.grayskull.spi.authn.GrayskullAuthentication;
import com.flipkart.grayskull.spi.models.AuditEntry;
import com.flipkart.grayskull.spi.models.Project;
import com.flipkart.grayskull.spi.repositories.ProjectRepository;
import com.flipkart.grayskull.valuereuse.HmacKeyService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Admin operations on a project's HMAC key for the secret value reuse check. */
@RestController
@RequestMapping("/v1/projects/{projectId}/hmac-keys")
@RequiredArgsConstructor
@Validated
public class HmacKeyController {

    private final HmacKeyService hmacKeyService;
    private final ProjectRepository projectRepository;
    private final KmsConfig kmsConfig;
    private final AsyncAuditLogger asyncAuditLogger;
    private final RequestUtils requestUtils;

    @Operation(summary = "Rotates the project's HMAC key: retires the active key and adds a new active one.")
    @PostMapping("/rotate")
    @PreAuthorize("@grayskullSecurity.hasPermission(#projectId, 'projects.hmac-key.rotate')")
    public ResponseTemplate<Map<String, Integer>> rotate(
            @PathVariable("projectId") @NotBlank @Size(max = 255) String projectId) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new NotFoundException("Project not found: " + projectId));
        String kmsKeyId = project.getKmsKeyId() == null || project.getKmsKeyId().isEmpty()
                ? kmsConfig.getDefaultKeyId() : project.getKmsKeyId();
        int newVersion = hmacKeyService.rotate(projectId, kmsKeyId);

        GrayskullAuthentication authentication =
                (GrayskullAuthentication) SecurityContextHolder.getContext().getAuthentication();
        asyncAuditLogger.log(AuditEntry.builder()
                .projectId(projectId)
                .resourceType(AuditConstants.RESOURCE_TYPE_PROJECT)
                .resourceName(projectId)
                .resourceVersion(newVersion)
                .action(AuditAction.ROTATE_HMAC_KEY.name())
                .userId(authentication.getName())
                .actorId(authentication.getActor())
                .ips(requestUtils.getRemoteIPs())
                .metadata(Map.of())
                .build());
        return ResponseTemplate.success(Map.of("keyVersion", newVersion), "Successfully rotated HMAC key.");
    }
}
