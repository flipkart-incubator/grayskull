package com.flipkart.grayskull.spi.repositories;

import com.flipkart.grayskull.spi.models.Sighting;

import java.util.List;

public interface SightingRepository {

    /** Idempotent: keeps the earliest {@code firstSeen}, the latest {@code lastSeen} and the highest hook version. */
    void upsertSightings(List<Sighting> sightings);
}
