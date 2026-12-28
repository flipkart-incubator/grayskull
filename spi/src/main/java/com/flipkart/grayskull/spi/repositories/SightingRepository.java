package com.flipkart.grayskull.spi.repositories;

import com.flipkart.grayskull.spi.models.Sighting;

import java.util.List;

/** Storage for sightings. The write is idempotent, so a re-sent batch is safe. */
public interface SightingRepository {

    /**
     * Upserts one record per sighting id: {@code firstSeen} keeps the earliest time, {@code lastSeen} the latest
     * and {@code refreshHookAppliedVersion} the highest value.
     */
    void upsertSightings(List<Sighting> sightings);
}
