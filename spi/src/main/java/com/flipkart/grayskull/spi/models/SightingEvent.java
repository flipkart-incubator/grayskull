package com.flipkart.grayskull.spi.models;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** One heartbeat entry and who reported it; stored as JSON in the local {@code access_events} table. */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class SightingEvent {

    /** Decides how the workload is identified. */
    public enum Caller { SDK_POD, SDK_VM, API }

    private Caller caller;
    private String projectId;
    private String secretName;
    private int version;
    /** Null when no refresh hook is registered. */
    private Integer refreshHookAppliedVersion;
    /** Workload fields as sent; only set for {@link Caller#SDK_POD}. */
    private String cluster;
    private String ns;
    private String kind;
    private String name;
    private String principal;
    private String host;
    /** Epoch millis. */
    private long timestamp;
}
