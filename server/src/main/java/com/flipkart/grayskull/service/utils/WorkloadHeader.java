package com.flipkart.grayskull.service.utils;

import com.flipkart.grayskull.spi.models.SightingEvent;

/** Parses {@code Grayskull-Workload}: {@code v1::cluster::ns::kind::name} is a pod, any other value a VM hostname, none an API caller. */
public record WorkloadHeader(SightingEvent.Caller caller, String cluster, String ns, String kind, String name,
                             String vmHost) {

    private static final String POD_PREFIX = "v1::";

    /** Fields are kept as sent, even when incomplete. */
    public static WorkloadHeader parse(String header) {
        if (header == null || header.isBlank()) {
            return new WorkloadHeader(SightingEvent.Caller.API, null, null, null, null, null);
        }
        if (!header.startsWith(POD_PREFIX)) {
            return new WorkloadHeader(SightingEvent.Caller.SDK_VM, null, null, null, null, header.trim());
        }
        String[] parts = header.split("::", -1);
        return new WorkloadHeader(SightingEvent.Caller.SDK_POD, part(parts, 1), part(parts, 2), part(parts, 3),
                part(parts, 4), null);
    }

    private static String part(String[] parts, int index) {
        return index < parts.length && !parts[index].isBlank() ? parts[index] : null;
    }
}
