package com.flipkart.grayskull.spimpl.repositories;

import com.flipkart.grayskull.spi.models.Sighting;
import com.flipkart.grayskull.spi.repositories.SightingRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.util.List;

/** Writes {@code sightings}; the write is an idempotent upsert. */
@Repository
@RequiredArgsConstructor
public class SightingRepositoryImpl implements SightingRepository {

    static final String SIGHTINGS = "sightings";

    private final MongoTemplate mongoTemplate;

    /** Who still holds version N, and which sightings are stale. The unique {@code _id} index is implicit. */
    @PostConstruct
    void ensureIndexes() {
        mongoTemplate.indexOps(SIGHTINGS).createIndex(
                new Index().on("secret_ref", Sort.Direction.ASC).on("version", Sort.Direction.ASC).named("secret_ref_version_idx"));
        mongoTemplate.indexOps(SIGHTINGS).createIndex(
                new Index().on("last_seen", Sort.Direction.ASC).named("last_seen_idx"));
    }

    @Override
    public void upsertSightings(List<Sighting> sightings) {
        if (sightings.isEmpty()) {
            return;
        }
        BulkOperations bulk = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, SIGHTINGS);
        for (Sighting sighting : sightings) {
            bulk.upsert(Query.query(Criteria.where("_id").is(sighting.getId())), sightingUpdate(sighting));
        }
        bulk.execute();
    }

    static Update sightingUpdate(Sighting sighting) {
        Update update = new Update()
                .min("first_seen", sighting.getFirstSeen())
                .max("last_seen", sighting.getLastSeen())
                .setOnInsert("secret_ref", sighting.getSecretRef())
                .setOnInsert("version", sighting.getVersion())
                .setOnInsert("workload", workloadDocument(sighting.getWorkload()))
                .setOnInsert("validated", false)
                .setOnInsert("validated_by", List.of());
        if (sighting.getRefreshHookAppliedVersion() != null) {
            update.max("refresh_hook_applied_version", sighting.getRefreshHookAppliedVersion());
        }
        // A heartbeat that reports a refresh hook upgrades the consumption; a plain read never downgrades it.
        if (Sighting.SDK_HOOK.equals(sighting.getConsumption())) {
            update.set("consumption", sighting.getConsumption());
        } else {
            update.setOnInsert("consumption", sighting.getConsumption());
        }
        return update;
    }

    private static Document workloadDocument(Sighting.Workload workload) {
        Document document = new Document();
        put(document, "cluster", workload.getCluster());
        put(document, "ns", workload.getNs());
        put(document, "kind", workload.getKind());
        put(document, "name", workload.getName());
        return document;
    }

    private static void put(Document document, String key, String value) {
        if (value != null) {
            document.append(key, value);
        }
    }
}
