package com.flipkart.grayskull.spimpl.repositories;

import com.flipkart.grayskull.spi.models.K8sSecretRef;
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

/** Writes {@code sightings} and {@code k8s_secret_mapping}; every write is an idempotent upsert. */
@Repository
@RequiredArgsConstructor
public class SightingRepositoryImpl implements SightingRepository {

    static final String SIGHTINGS = "sightings";
    static final String K8S_SECRET_MAPPING = "k8s_secret_mapping";
    private static final String K8S_SECRETS = "k8s_secrets";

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

    /**
     * One entry per (cluster, ns, name) in the secret's {@code k8s_secrets}. Ordered, because each ref is three steps:
     * make sure the document exists, update the entry if it is there and not newer, else push it.
     */
    @Override
    public void upsertK8sSecrets(List<K8sSecretRef> refs) {
        if (refs.isEmpty()) {
            return;
        }
        BulkOperations bulk = mongoTemplate.bulkOps(BulkOperations.BulkMode.ORDERED, K8S_SECRET_MAPPING);
        for (K8sSecretRef ref : refs) {
            Criteria sameEntry = Criteria.where("cluster").is(ref.getCluster())
                    .and("ns").is(ref.getNs()).and("name").is(ref.getName());
            Criteria olderEntry = Criteria.where("cluster").is(ref.getCluster())
                    .and("ns").is(ref.getNs()).and("name").is(ref.getName())
                    .and("last_seen").lte(ref.getLastSeen());
            bulk.upsert(Query.query(Criteria.where("_id").is(ref.getSecretRef())),
                    new Update().setOnInsert(K8S_SECRETS, List.of()));
            bulk.updateOne(Query.query(Criteria.where("_id").is(ref.getSecretRef())
                            .and(K8S_SECRETS).elemMatch(olderEntry)),
                    new Update()
                            .set(K8S_SECRETS + ".$.version", ref.getVersion())
                            .set(K8S_SECRETS + ".$.last_seen", ref.getLastSeen())
                            .set(K8S_SECRETS + ".$.source", ref.getSource()));
            bulk.updateOne(Query.query(Criteria.where("_id").is(ref.getSecretRef())
                            .and(K8S_SECRETS).not().elemMatch(sameEntry)),
                    new Update().push(K8S_SECRETS, new Document()
                            .append("cluster", ref.getCluster())
                            .append("ns", ref.getNs())
                            .append("name", ref.getName())
                            .append("version", ref.getVersion())
                            .append("last_seen", ref.getLastSeen())
                            .append("source", ref.getSource())));
        }
        bulk.execute();
    }
}
