package com.flipkart.grayskull.controllers;

import com.flipkart.grayskull.models.dto.rotation.CreateRotationPolicyRequest;
import com.flipkart.grayskull.models.dto.rotation.ListRotationPoliciesResponse;
import com.flipkart.grayskull.models.dto.rotation.RotationPolicyResponse;
import com.flipkart.grayskull.models.dto.rotation.UpdateRotationPolicyRequest;
import com.flipkart.grayskull.service.interfaces.RotationPolicyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/** CRUD for rotation policies; authz is checked in the service because it depends on the policy's scope. */
@RestController
@RequestMapping("/v1/rotation-policies")
@RequiredArgsConstructor
@Validated
public class RotationPolicyController {

    private static final String METADATA_PARAM_PREFIX = "metadata.";

    private final RotationPolicyService rotationPolicyService;

    @Operation(summary = "Creates a rotation policy at GLOBAL, PROJECT or SECRET scope.")
    @PostMapping
    public ResponseEntity<RotationPolicyResponse> createPolicy(@RequestBody CreateRotationPolicyRequest request) {
        return ResponseEntity.ok(rotationPolicyService.createPolicy(request));
    }

    @Operation(summary = "Reads an ACTIVE rotation policy.")
    @GetMapping("/{policyId}")
    public ResponseEntity<RotationPolicyResponse> getPolicy(
            @PathVariable("policyId") @NotBlank @Size(max = 255) String policyId) {
        return ResponseEntity.ok(rotationPolicyService.getPolicy(policyId));
    }

    @Operation(summary = "Finds rotation policies. Only ACTIVE ones unless state=DISABLED. Metadata is filtered with "
            + "metadata.<key>=<value> parameters. Paged with offset and limit (max 100).")
    @GetMapping
    public ResponseEntity<ListRotationPoliciesResponse> findPolicies(
            @RequestParam(name = "scope", required = false) String scope,
            @RequestParam(name = "secret_type", required = false) String secretType,
            @RequestParam(name = "project", required = false) String project,
            @RequestParam(name = "secret_name", required = false) String secretName,
            @RequestParam(name = "state", required = false) String state,
            @RequestParam(name = "offset", defaultValue = "0") @Min(0) int offset,
            @RequestParam(name = "limit", defaultValue = "10") @Min(1) @Max(100) int limit,
            @Parameter(hidden = true) @RequestParam Map<String, String> allParams) {
        Map<String, String> metadata = new HashMap<>();
        allParams.forEach((key, value) -> {
            if (key.startsWith(METADATA_PARAM_PREFIX) && key.length() > METADATA_PARAM_PREFIX.length()) {
                metadata.put(key.substring(METADATA_PARAM_PREFIX.length()), value);
            }
        });
        return ResponseEntity.ok(rotationPolicyService.findPolicies(scope, secretType,
                metadata.isEmpty() ? null : metadata, project, secretName, state, offset, limit));
    }

    @Operation(summary = "Updates the spec, revoke and notify groups of an ACTIVE rotation policy.")
    @PatchMapping("/{policyId}")
    public ResponseEntity<RotationPolicyResponse> updatePolicy(
            @PathVariable("policyId") @NotBlank @Size(max = 255) String policyId,
            @RequestBody UpdateRotationPolicyRequest request) {
        return ResponseEntity.ok(rotationPolicyService.updatePolicy(policyId, request));
    }

    @Operation(summary = "Soft-deletes (destroy=false) or hard-deletes (destroy=true) a rotation policy. "
            + "Hard delete needs the policy to be DISABLED first.")
    @DeleteMapping("/{policyId}")
    public ResponseEntity<Object> deletePolicy(
            @PathVariable("policyId") @NotBlank @Size(max = 255) String policyId,
            @RequestParam(name = "destroy", defaultValue = "false") boolean destroy) {
        if (destroy) {
            return ResponseEntity.ok(rotationPolicyService.destroyPolicy(policyId));
        }
        return ResponseEntity.ok(rotationPolicyService.disablePolicy(policyId));
    }
}
