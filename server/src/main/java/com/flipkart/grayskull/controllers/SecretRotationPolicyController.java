package com.flipkart.grayskull.controllers;

import com.flipkart.grayskull.models.dto.rotation.EffectiveRotationPolicy;
import com.flipkart.grayskull.service.interfaces.RotationPolicyService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets secret owners see the rotation policy values that apply to their secret and which policy each value came from.
 */
@RestController
@RequestMapping("/v1/projects/{projectId}/secrets/{secretName}/rotation-policy")
@RequiredArgsConstructor
@Validated
public class SecretRotationPolicyController {

    private final RotationPolicyService rotationPolicyService;

    @Operation(summary = "Shows the effective rotation policy of a secret: every value after merging SECRET over "
            + "PROJECT over GLOBAL, and the id of the policy each value came from.")
    @GetMapping
    @PreAuthorize("@grayskullSecurity.hasPermission(#projectId, #secretName, 'secrets.read.metadata')")
    public ResponseEntity<EffectiveRotationPolicy> getEffectivePolicy(
            @PathVariable("projectId") @NotBlank @Size(max = 255) String projectId,
            @PathVariable("secretName") @NotBlank @Size(max = 255) String secretName) {
        return ResponseEntity.ok(rotationPolicyService.getEffectivePolicy(projectId, secretName));
    }
}
