package com.flipkart.grayskull.service.impl;

import com.flipkart.grayskull.models.dto.request.HeldSecret;
import com.flipkart.grayskull.service.interfaces.HeartbeatService;
import com.flipkart.grayskull.service.utils.AuthnUtil;
import com.flipkart.grayskull.service.utils.WorkloadHeader;
import com.flipkart.grayskull.spi.SightingRecorder;
import com.flipkart.grayskull.spi.models.SightingEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.List;

@Service
@RequiredArgsConstructor
public class HeartbeatServiceImpl implements HeartbeatService {

    private final SightingRecorder sightingRecorder;
    private final AuthnUtil authnUtil;
    private final Clock clock = Clock.systemUTC();

    @Override
    public void recordHeartbeat(String workloadHeader, String clientHost, List<HeldSecret> secrets) {
        WorkloadHeader workload = WorkloadHeader.parse(workloadHeader);
        String principal = authnUtil.getCurrentUsername();
        // SDK on a VM reports its hostname in the header; everyone else is seen from the client address.
        String host = workload.caller() == SightingEvent.Caller.SDK_VM ? workload.vmHost() : clientHost;
        long now = clock.millis();
        for (HeldSecret secret : secrets) {
            sightingRecorder.record(SightingEvent.builder()
                    .source(SightingEvent.Source.HEARTBEAT)
                    .caller(workload.caller())
                    .projectId(secret.getProjectId())
                    .secretName(secret.getSecretName())
                    .version(secret.getVersion())
                    .refreshHookAppliedVersion(secret.getRefreshHookAppliedVersion())
                    .cluster(workload.cluster())
                    .ns(workload.ns())
                    .kind(workload.kind())
                    .name(workload.name())
                    .principal(principal)
                    .host(host)
                    .timestamp(now)
                    .build());
        }
    }
}
