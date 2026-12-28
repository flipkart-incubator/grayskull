package com.flipkart.grayskull.controllers;

import com.flipkart.grayskull.authz.GrayskullSecurity;
import com.flipkart.grayskull.models.dto.request.HeartbeatRequest;
import com.flipkart.grayskull.models.dto.request.HeldSecret;
import com.flipkart.grayskull.service.interfaces.HeartbeatService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Records the secrets, and their versions, that a workload holds. */
@RestController
@RequestMapping("/v1/client/heartbeat")
@RequiredArgsConstructor
@Validated
public class HeartbeatController {
    static final String WORKLOAD_HEADER = "Grayskull-Workload";
    static final String READ_ACTION = "secrets.read.value";

    private final HeartbeatService heartbeatService;
    private final GrayskullSecurity grayskullSecurity;

    @Operation(summary = "Records the secrets, and their versions, that a workload holds.")
    @PostMapping
    public ResponseEntity<Void> recordHeartbeat(
            @RequestHeader(value = WORKLOAD_HEADER, required = false) @Size(max = 512) String workload,
            HttpServletRequest httpRequest,
            @Valid @RequestBody HeartbeatRequest request) {
        // An entry is recorded only if the caller can read that secret; the others are skipped.
        List<HeldSecret> readable = grayskullSecurity.filterReadable(request.getSecrets(), READ_ACTION);
        if (!readable.isEmpty()) {
            heartbeatService.recordHeartbeat(workload, httpRequest.getRemoteAddr(), readable);
        }
        return ResponseEntity.noContent().build();
    }
}
