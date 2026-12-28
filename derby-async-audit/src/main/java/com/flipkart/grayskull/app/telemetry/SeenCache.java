package com.flipkart.grayskull.app.telemetry;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Drops repeat reads before they reach Derby. A key is (caller, secret, version), so a new version always misses.
 * Bounded: when full the oldest entry goes, which only costs an extra write.
 */
final class SeenCache {

    private final long ttlNanos;
    private final LongSupplier nanoClock;
    private final Map<String, Long> seenAt;

    SeenCache(long ttlNanos, int maxSize, LongSupplier nanoClock) {
        this.ttlNanos = ttlNanos;
        this.nanoClock = nanoClock;
        this.seenAt = new LinkedHashMap<>() {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
                return size() > maxSize;
            }
        };
    }

    /** True when the key has not been seen within the TTL; the key is then marked seen. */
    synchronized boolean shouldRecord(String key) {
        long now = nanoClock.getAsLong();
        Long last = seenAt.get(key);
        if (last != null && now - last < ttlNanos) {
            return false;
        }
        seenAt.remove(key); // re-insert so insertion order is recording order
        seenAt.put(key, now);
        return true;
    }
}
