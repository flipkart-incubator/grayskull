package com.flipkart.grayskull.spi.models;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One heartbeat entry and who reported it. Serialized as JSON into the local {@code access_events} table,
 * then collapsed and flushed to {@code sightings}.
 */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class SightingEvent {

    /** Kind of caller, which decides how the workload is identified. */
    public enum Caller {
        /** SDK in a pod: cluster, ns, kind, name from Grayskull-Workload, plus host. */
        SDK_POD,
        /** SDK on a VM: principal and the hostname sent in Grayskull-Workload. */
        SDK_VM,
        /** Raw API caller: principal and client address. */
        API
    }

    private Caller caller;
    private String projectId;
    private String secretName;
    /** Version the workload reports holding. */
    private int version;
    /** Newest version a refresh hook succeeded for; null when no hook. */
    private Integer refreshHookAppliedVersion;
    /** Workload fields as sent. */
    private String cluster;
    private String ns;
    private String kind;
    private String name;
    private String principal;
    private String host;
    /** Epoch millis of the read. */
    private long timestamp;
}
