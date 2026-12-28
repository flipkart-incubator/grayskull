package com.flipkart.grayskull.service.interfaces;

import com.flipkart.grayskull.models.dto.request.HeldSecret;

import java.util.List;

public interface HeartbeatService {

    /** Records each entry as a sighting of the calling workload; {@code workloadHeader} is null for a raw API caller. */
    void recordHeartbeat(String workloadHeader, String clientHost, List<HeldSecret> secrets);
}
