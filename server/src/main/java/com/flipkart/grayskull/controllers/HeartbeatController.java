package com.flipkart.grayskull.controllers;

import com.flipkart.grayskull.authz.GrayskullSecurity;
import com.flipkart.grayskull.models.dto.request.HeartbeatRequest;
import com.flipkart.grayskull.models.dto.request.HeldSecret;
import com.flipkart.grayskull.service.interfaces.HeartbeatService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Records the secrets a workload holds; {@code /v1/heartbeat} is a legacy alias. */
@RestController
@RequestMapping({"/v1/client/heartbeat", "/v1/heartbeat"})
@RequiredArgsConstructor
@Validated
public class HeartbeatController {

    static final String WORKLOAD_HEADER = "Grayskull-Workload";
    static final String USER_AGENT_HEADER = "User-Agent";

    private final HeartbeatService heartbeatService;
    private final GrayskullSecurity grayskullSecurity;

    @Operation(summary = "Records the secrets, and their versions, that a workload holds.")
    @PostMapping
    public ResponseEntity<Void> recordHeartbeat(
            @RequestHeader(WORKLOAD_HEADER) @NotBlank @Size(max = 512) String workload,
            @RequestHeader(value = USER_AGENT_HEADER, required = false) String userAgent,
            @Valid @RequestBody HeartbeatRequest request) {

        // Entries the caller cannot read are skipped, not rejected.
        List<HeldSecret> readable = grayskullSecurity.filterAuthorizedHeldSecrets(request.getSecrets(), "secrets.read.value");
        if (!readable.isEmpty()) {
            heartbeatService.recordHeartbeat(workload, userAgent, readable);
        }
        return ResponseEntity.noContent().build();
    }
}
