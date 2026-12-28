package com.flipkart.grayskull.service.utils;

import com.flipkart.grayskull.spi.models.SightingEvent;

/**
 * Parses the {@code Grayskull-Workload} header. Fields are kept as sent, even when incomplete: for some kinds,
 * such as DaemonSets, the header may not carry the full workload.
 * <ul>
 * <li>{@code v1::<cluster>::<namespace>::<kind>::<name>}: an SDK in a pod.</li>
 * <li>any other value: the hostname of a VM running the SDK.</li>
 * <li>absent: a raw API caller.</li>
 * </ul>
 */
public record WorkloadHeader(SightingEvent.Caller caller, String cluster, String ns, String kind, String name,
                             String vmHost) {

    static final String POD_PREFIX = "v1::";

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
