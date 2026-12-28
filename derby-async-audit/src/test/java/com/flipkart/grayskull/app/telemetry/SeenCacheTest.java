package com.flipkart.grayskull.app.telemetry;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SeenCacheTest {

    private final AtomicLong now = new AtomicLong();

    @Test
    void repeatWithinTtlIsDropped_thenRecordedAgainAfterTtl() {
        SeenCache cache = new SeenCache(100, 10, now::get);
        assertTrue(cache.shouldRecord("pod|s|7"));
        now.set(99);
        assertFalse(cache.shouldRecord("pod|s|7"));
        now.set(100);
        assertTrue(cache.shouldRecord("pod|s|7"));
    }

    @Test
    void newVersionOrCallerAlwaysMisses() {
        SeenCache cache = new SeenCache(100, 10, now::get);
        assertTrue(cache.shouldRecord("pod|s|7"));
        assertTrue(cache.shouldRecord("pod|s|8"));
        assertTrue(cache.shouldRecord("other|s|7"));
    }

    @Test
    void whenFullTheOldestIsEvicted() {
        SeenCache cache = new SeenCache(1_000, 2, now::get);
        assertTrue(cache.shouldRecord("a"));
        assertTrue(cache.shouldRecord("b"));
        assertTrue(cache.shouldRecord("c")); // evicts a
        assertFalse(cache.shouldRecord("b"));
        assertTrue(cache.shouldRecord("a")); // an eviction only costs an extra write
    }
}
