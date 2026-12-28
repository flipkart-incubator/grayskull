package com.flipkart.grayskull.spi.models;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** A workload holding a version of a secret: one record per workload, secret and version. */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class Sighting {

    public static final String SDK_HOOK = "sdk_hook";
    public static final String SDK_NO_HOOK = "sdk_no_hook";
    public static final String VM = "vm";
    public static final String API = "api";

    /** {@code <secretRef>|<version>|<workload key>}. */
    private String id;
    /** The secret's id. */
    private String secretRef;
    private int version;
    private Workload workload;
    private String consumption;
    private Integer refreshHookAppliedVersion;
    private Instant firstSeen;
    private Instant lastSeen;

    /** As sent; VM and API callers only have a {@code principal@host} name. */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Workload {
        private String cluster;
        private String ns;
        private String kind;
        private String name;
    }
}
