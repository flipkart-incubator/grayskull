package com.flipkart.grayskull.spi.models;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One successful secret read (or heartbeat entry) and who made it. Serialized as JSON into the
 * local {@code access_events} table, then collapsed and flushed to {@code sightings} /
 * {@code k8s_secret_mapping}.
 */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class SightingEvent {

    /** The call that produced the event. */
    public enum Source { GET, BATCH, WEBHOOK, HEARTBEAT }

    /** Kind of caller, which decides how the workload is identified. */
    public enum Caller {
        /** SDK in a pod: cluster, ns, kind, name from Grayskull-Workload, plus host. */
        SDK_POD,
        /** SDK on a VM: principal and the hostname sent in Grayskull-Workload. */
        SDK_VM,
        /** Admission webhook: cluster, ns and K8s Secret name from X-Audit-Context. */
        WEBHOOK,
        /** Raw API caller: principal and client address. */
        API
    }

    private Source source;
    private Caller caller;
    private String projectId;
    private String secretName;
    /** Version served, injected or reported. */
    private int version;
    /** Heartbeat only: newest version a refresh hook succeeded for; null when no hook. */
    private Integer refreshHookAppliedVersion;
    /** Workload fields as sent; for the webhook only cluster and ns are set. */
    private String cluster;
    private String ns;
    private String kind;
    private String name;
    private String principal;
    private String host;
    /** Webhook only: the K8s Secret name. */
    private String k8sSecretName;
    /** Epoch millis of the read. */
    private long timestamp;
}
