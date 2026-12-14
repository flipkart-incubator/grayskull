package com.flipkart.grayskull.valuereuse;

import com.flipkart.grayskull.entities.ProjectEntity;
import com.flipkart.grayskull.spi.EncryptionService;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.AggregationUpdate;
import org.springframework.data.mongodb.core.aggregation.SetOperation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.Date;
import java.util.List;

/**
 * Manages the per-project HMAC keys stored in the project document ({@code hmacKeys}).
 * <p>
 * Keys are append-only (never deleted, only retired), so they are read and written outside the caller's
 * transaction: a key added by a request that later rolls back is still a valid key, and concurrent first
 * requests settle on one key through a single-document conditional update instead of failing with a
 * transaction write conflict. The one exception is a project created in the caller's still-uncommitted
 * transaction, which is not visible outside it; its first key is added inside that transaction.
 */
@Service
@Slf4j
public class HmacKeyService {

    private static final int KEY_BYTES = 32;

    private final MongoTemplate mongoTemplate;
    private final EncryptionService encryptionService;
    private final TransactionTemplate outsideTransaction;
    private final SecureRandom secureRandom = new SecureRandom();

    public HmacKeyService(MongoTemplate mongoTemplate, EncryptionService encryptionService,
                          PlatformTransactionManager transactionManager) {
        this.mongoTemplate = mongoTemplate;
        this.encryptionService = encryptionService;
        this.outsideTransaction = new TransactionTemplate(transactionManager);
        this.outsideTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_NOT_SUPPORTED);
    }

    /** Loads the project's keys without decrypting or creating any. */
    public KeyRing keyRing(String projectId, String kmsKeyId) {
        return new KeyRing(projectId, loadKeys(projectId), this::decrypt, () -> ensureKeys(projectId, kmsKeyId));
    }

    /**
     * Retires the current key and adds a new ACTIVE one in a single update on the project document.
     * Always runs outside any caller transaction. Fails if the key list changed since it was read
     * (a concurrent rotation).
     *
     * @return the new key version
     */
    public int rotate(String projectId, String kmsKeyId) {
        List<HmacKey> keys = ensureKeys(projectId, kmsKeyId);
        int newVersion = keys.stream().max(Comparator.comparingInt(HmacKey::getVersion)).orElseThrow().getVersion() + 1;
        Document retireAll = new Document("$map", new Document("input", "$hmacKeys").append("as", "k")
                .append("in", new Document("$mergeObjects",
                        List.of("$$k", new Document("state", KeyState.RETIRED.name())))));
        // $literal so ciphertext starting with '$' is not read as a field path.
        Document newKeys = new Document("$concatArrays", List.of(
                retireAll,
                List.of(new Document("$literal", newKeyDocument(newVersion, KeyState.ACTIVE, kmsKeyId)))));
        AggregationUpdate update = AggregationUpdate.update().set(SetOperation.set("hmacKeys").toValue(newKeys));
        Query unchanged = Query.query(Criteria.where("_id").is(projectId).and("hmacKeys").size(keys.size()));

        Long matched = outsideTransaction.execute(
                status -> mongoTemplate.updateFirst(unchanged, update, ProjectEntity.class).getMatchedCount());
        if (matched == null || matched == 0) {
            throw new IllegalStateException("HMAC key rotation conflicted with a concurrent change for " + projectId);
        }
        log.info("Rotated HMAC key: project={}, newVersion={}", projectId, newVersion);
        return newVersion;
    }

    private List<HmacKey> loadKeys(String projectId) {
        List<HmacKey> keys = outsideTransaction.execute(status -> readKeys(projectId));
        // A project created in the caller's uncommitted transaction is only visible inside it.
        return keys == null || keys.isEmpty() ? readKeys(projectId) : keys;
    }

    /** Returns the project's keys, creating the first one if it has none. */
    private List<HmacKey> ensureKeys(String projectId, String kmsKeyId) {
        List<HmacKey> keys = outsideTransaction.execute(status -> {
            addFirstKeyIfMissing(projectId, kmsKeyId);
            return readKeys(projectId);
        });
        if (keys != null && !keys.isEmpty()) {
            return keys;
        }
        // Project not committed yet: it was created in the caller's transaction, so add the key there.
        addFirstKeyIfMissing(projectId, kmsKeyId);
        return readKeys(projectId);
    }

    /** Matches only while hmacKeys is missing or empty, so concurrent first requests cannot both add a key. */
    private void addFirstKeyIfMissing(String projectId, String kmsKeyId) {
        mongoTemplate.updateFirst(
                Query.query(Criteria.where("_id").is(projectId).and("hmacKeys.0").exists(false)),
                new Update().push("hmacKeys", newKeyDocument(1, KeyState.ACTIVE, kmsKeyId)),
                ProjectEntity.class);
    }

    private List<HmacKey> readKeys(String projectId) {
        ProjectEntity project = mongoTemplate.findById(projectId, ProjectEntity.class);
        return project == null || project.getHmacKeys() == null ? List.of() : project.getHmacKeys();
    }

    private Document newKeyDocument(int version, KeyState state, String kmsKeyId) {
        byte[] raw = new byte[KEY_BYTES];
        secureRandom.nextBytes(raw);
        String encrypted = encryptionService.encrypt(Base64.getEncoder().encodeToString(raw), kmsKeyId);
        Arrays.fill(raw, (byte) 0);
        return new Document("version", version)
                .append("encryptedKey", encrypted)
                .append("kmsKeyId", kmsKeyId)
                .append("state", state.name())
                .append("createdAt", Date.from(Instant.now()));
    }

    private byte[] decrypt(HmacKey key) {
        return Base64.getDecoder().decode(encryptionService.decrypt(key.getEncryptedKey(), key.getKmsKeyId()));
    }
}
