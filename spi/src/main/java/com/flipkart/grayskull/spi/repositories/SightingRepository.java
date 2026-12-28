package com.flipkart.grayskull.spi.repositories;

import com.flipkart.grayskull.spi.models.K8sSecretRef;
import com.flipkart.grayskull.spi.models.Sighting;

import java.util.List;

/** Storage for sightings. Both writes are idempotent, so a re-sent batch is safe. */
public interface SightingRepository {

    /**
     * Upserts one record per sighting id: {@code firstSeen} keeps the earliest time, {@code lastSeen} the latest
     * and {@code refreshHookAppliedVersion} the highest value.
     */
    void upsertSightings(List<Sighting> sightings);

    /**
     * Updates, in place, the entry for each (secretRef, cluster, ns, name) with the latest version and
     * {@code lastSeen}, adding it when missing.
     */
    void upsertK8sSecrets(List<K8sSecretRef> refs);
}
