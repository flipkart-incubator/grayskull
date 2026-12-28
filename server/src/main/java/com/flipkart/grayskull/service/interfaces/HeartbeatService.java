package com.flipkart.grayskull.service.interfaces;

import com.flipkart.grayskull.models.dto.request.HeldSecret;

import java.util.List;

/** Records which secrets, at which versions, workloads hold. */
public interface HeartbeatService {

    /**
     * Records each entry as a sighting of the calling workload.
     *
     * @param workloadHeader the {@code Grayskull-Workload} header, null for a raw API caller
     * @param clientHost     the caller's address
     * @param secrets        the entries the caller may read
     */
    void recordHeartbeat(String workloadHeader, String clientHost, List<HeldSecret> secrets);
}
