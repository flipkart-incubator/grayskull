package com.flipkart.grayskull.valuereuse;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.data.mongodb.core.index.MongoPersistentEntityIndexResolver;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * Stores and checks HMAC fingerprints of secret values so an upgrade that reuses one of the last
 * {@value #RETAINED_VERSIONS} values can be rejected, even after an old version's value is deleted.
 * <p>
 * fingerprint = HMAC-SHA256(projectKey, secretId + ":" + privatePart). The secret id is a Mongo id and has no ':'.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SecretFingerprintService {

    static final int RETAINED_VERSIONS = 3;
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final SecretFingerprintMongoRepository repository;
    private final HmacKeyService hmacKeyService;
    private final MongoTemplate mongoTemplate;

    /**
     * Creates the unique (secretId, dataVersion) index from the entity's annotations, so it exists even where
     * {@code spring.data.mongodb.auto-index-creation} is off. Runs in the background after startup and never
     * blocks or fails it (no Mongo yet, or an index that already exists, only logs).
     */
    @EventListener(ApplicationReadyEvent.class)
    void createIndexes() {
        CompletableFuture.runAsync(() -> {
            try {
                IndexOperations indexOps = mongoTemplate.indexOps(SecretFingerprintEntity.class);
                new MongoPersistentEntityIndexResolver(mongoTemplate.getConverter().getMappingContext())
                        .resolveIndexFor(SecretFingerprintEntity.class)
                        .forEach(index -> indexOps.createIndex(index));
            } catch (RuntimeException e) {
                log.warn("Could not create the secretFingerprint index at startup: {}", e.getMessage());
            }
        });
    }

    /** The project's HMAC keys for one request; pass the same ring to {@link #checkNotReused} and {@link #record}. */
    public KeyRing keyRing(String projectId, String kmsKeyId) {
        return hmacKeyService.keyRing(projectId, kmsKeyId);
    }

    /**
     * Rejects {@code newPrivatePart} if it matches versions N, N-1 or N-2 of the secret (N = currentVersion).
     * Must run before anything is saved.
     */
    public void checkNotReused(KeyRing keys, String projectId, String secretName, String secretId,
                               long currentVersion, String newPrivatePart) {
        if (isEmpty(newPrivatePart)) {
            return;
        }
        List<Long> versions = new ArrayList<>();
        for (long v = currentVersion; v > currentVersion - RETAINED_VERSIONS && v >= 1; v--) {
            versions.add(v);
        }
        List<SecretFingerprintEntity> rows = repository.findBySecretIdAndDataVersionIn(secretId, versions);
        if (rows.isEmpty()) {
            return;
        }
        Map<Integer, List<SecretFingerprintEntity>> byKeyVersion =
                rows.stream().collect(Collectors.groupingBy(SecretFingerprintEntity::getKeyVersion));
        boolean reused = false;
        for (Map.Entry<Integer, List<SecretFingerprintEntity>> entry : byKeyVersion.entrySet()) {
            byte[] candidate = fingerprint(keys.key(entry.getKey()), secretId, newPrivatePart);
            for (SecretFingerprintEntity row : entry.getValue()) {
                // Non-short-circuit so timing does not reveal which row matched.
                reused |= MessageDigest.isEqual(candidate, decodeStored(row));
            }
        }
        if (!reused) {
            return;
        }
        log.warn("Rejected secret value reuse: project={}, secret={}", projectId, secretName);
        throw new SecretValueReusedException();
    }

    /**
     * Stores the fingerprint of a new version with the active key and drops rows older than N-2.
     * Call in the same transaction as the version itself.
     */
    public void record(KeyRing keys, String secretId, long version, String privatePart) {
        if (isEmpty(privatePart)) {
            return;
        }
        int keyVersion = keys.activeVersion();
        byte[] fp = fingerprint(keys.key(keyVersion), secretId, privatePart);
        repository.insert(SecretFingerprintEntity.builder()
                .secretId(secretId)
                .dataVersion(version)
                .fingerprint(Base64.getEncoder().encodeToString(fp))
                .keyVersion(keyVersion)
                .createdAt(Instant.now())
                .build());
        repository.deleteBySecretIdAndDataVersionLessThan(secretId, version - RETAINED_VERSIONS + 1);
    }

    public void deleteAll(String secretId) {
        repository.deleteAllBySecretId(secretId);
    }

    /** A malformed stored row is a server-side fault: fail closed with a 500, not a client 400. */
    private static byte[] decodeStored(SecretFingerprintEntity row) {
        try {
            return Base64.getDecoder().decode(row.getFingerprint());
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new IllegalStateException("Malformed fingerprint row " + row.getId(), e);
        }
    }

    /** A secret with no private part skips the check. */
    private static boolean isEmpty(String privatePart) {
        return privatePart == null || privatePart.isEmpty();
    }

    static byte[] fingerprint(byte[] key, String secretId, String privatePart) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(key, HMAC_ALGORITHM));
            return mac.doFinal((secretId + ":" + privatePart).getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC computation failed", e);
        }
    }
}
