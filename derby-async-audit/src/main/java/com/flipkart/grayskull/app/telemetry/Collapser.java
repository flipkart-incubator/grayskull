package com.flipkart.grayskull.app.telemetry;

import com.flipkart.grayskull.spi.models.SightingEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Collapses rows with the same key into one before the upsert: workload + secret + version, or, for webhook calls,
 * cluster + namespace + K8s Secret name + secret. Keeps the earliest and latest time and the highest hook version.
 */
final class Collapser {

    private Collapser() {
    }

    static final class Group {
        final SightingEvent event;
        long firstSeen;
        long lastSeen;
        Integer refreshHookAppliedVersion;
        /** Version of the newest row, which is what the webhook mapping keeps. */
        int latestVersion;

        Group(SightingEvent event) {
            this.event = event;
            this.firstSeen = event.getTimestamp();
            this.lastSeen = event.getTimestamp();
            this.latestVersion = event.getVersion();
            this.refreshHookAppliedVersion = event.getRefreshHookAppliedVersion();
        }

        void add(SightingEvent other) {
            firstSeen = Math.min(firstSeen, other.getTimestamp());
            if (other.getTimestamp() >= lastSeen) {
                lastSeen = other.getTimestamp();
                latestVersion = other.getVersion();
            }
            if (other.getRefreshHookAppliedVersion() != null) {
                refreshHookAppliedVersion = refreshHookAppliedVersion == null
                        ? other.getRefreshHookAppliedVersion()
                        : Integer.valueOf(Math.max(refreshHookAppliedVersion, other.getRefreshHookAppliedVersion()));
            }
        }
    }

    static List<Group> collapse(List<SightingEvent> events) {
        Map<String, Group> groups = new LinkedHashMap<>();
        for (SightingEvent event : events) {
            groups.merge(key(event), new Group(event), (existing, added) -> {
                existing.add(event);
                return existing;
            });
        }
        return new ArrayList<>(groups.values());
    }

    private static String key(SightingEvent event) {
        String secret = event.getProjectId() + '|' + event.getSecretName();
        if (event.getCaller() == SightingEvent.Caller.WEBHOOK) {
            return "webhook|" + secret + '|' + callerKey(event);
        }
        return "workload|" + secret + '|' + event.getVersion() + '|' + callerKey(event);
    }

    /**
     * Identifies the caller: {@code cluster/ns/kind/name} for an SDK in a pod, {@code cluster/ns/k8sSecret} for the
     * webhook, {@code principal@host} otherwise. Fields are as sent; a missing one is empty.
     */
    static String callerKey(SightingEvent event) {
        if (event.getCaller() == SightingEvent.Caller.SDK_POD) {
            return nz(event.getCluster()) + '/' + nz(event.getNs()) + '/' + nz(event.getKind()) + '/' + nz(event.getName());
        }
        if (event.getCaller() == SightingEvent.Caller.WEBHOOK) {
            return nz(event.getCluster()) + '/' + nz(event.getNs()) + '/' + nz(event.getK8sSecretName());
        }
        return nz(event.getPrincipal()) + '@' + nz(event.getHost());
    }

    private static String nz(String value) {
        return value == null ? "" : value;
    }
}
