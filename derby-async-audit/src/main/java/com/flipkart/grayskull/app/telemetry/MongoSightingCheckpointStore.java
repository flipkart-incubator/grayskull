package com.flipkart.grayskull.app.telemetry;

import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;

/** Checkpoints in the {@code sighting_checkpoint} collection, one document per pod. */
@RequiredArgsConstructor
public class MongoSightingCheckpointStore implements SightingCheckpointStore {

    static final String COLLECTION = "sighting_checkpoint";

    private final MongoTemplate mongoTemplate;

    @Override
    public long load(String nodeName) {
        Document checkpoint = mongoTemplate.findById(nodeName, Document.class, COLLECTION);
        return checkpoint == null ? 0L : ((Number) checkpoint.get("logId")).longValue();
    }

    @Override
    public void save(String nodeName, long logId) {
        mongoTemplate.upsert(Query.query(Criteria.where("_id").is(nodeName)),
                new Update().set("logId", logId).set("lastModifiedAt", Instant.now()), COLLECTION);
    }
}
