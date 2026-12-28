package com.flipkart.grayskull.app.telemetry;

import com.flipkart.grayskull.spi.models.SightingEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Collapses rows with the same key (workload + secret + version) into one before the upsert. Keeps the earliest and
 * latest time and the highest hook version.
 */
final class Collapser {

    private Collapser() {
    }

    static final class Group {
        final SightingEvent event;
        long firstSeen;
        long lastSeen;
        Integer refreshHookAppliedVersion;

        Group(SightingEvent event) {
            this.event = event;
            this.firstSeen = event.getTimestamp();
            this.lastSeen = event.getTimestamp();
            this.refreshHookAppliedVersion = event.getRefreshHookAppliedVersion();
        }

        void add(SightingEvent other) {
            firstSeen = Math.min(firstSeen, other.getTimestamp());
            lastSeen = Math.max(lastSeen, other.getTimestamp());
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
        return event.getProjectId() + '|' + event.getSecretName() + '|' + event.getVersion() + '|' + callerKey(event);
    }

    /**
     * Identifies the caller: {@code cluster/ns/kind/name} for an SDK in a pod, {@code principal@host} otherwise.
     * Fields are as sent; a missing one is empty.
     */
    static String callerKey(SightingEvent event) {
        if (event.getCaller() == SightingEvent.Caller.SDK_POD) {
            return nz(event.getCluster()) + '/' + nz(event.getNs()) + '/' + nz(event.getKind()) + '/' + nz(event.getName());
        }
        return nz(event.getPrincipal()) + '@' + nz(event.getHost());
    }

    private static String nz(String value) {
        return value == null ? "" : value;
    }
}
