package com.flipkart.grayskull.valuereuse;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A project's HMAC keys for one request. Each key version is decrypted through the KMS at most once,
 * and the project's first key is only created when a fingerprint is actually written.
 */
public final class KeyRing {
    private final String projectId;
    private final Function<HmacKey, byte[]> decrypt;
    private final Supplier<List<HmacKey>> ensureKeys;
    private final Map<Integer, byte[]> plain = new HashMap<>();
    private List<HmacKey> keys;

    KeyRing(String projectId, List<HmacKey> keys, Function<HmacKey, byte[]> decrypt,
            Supplier<List<HmacKey>> ensureKeys) {
        this.projectId = projectId;
        this.keys = keys;
        this.decrypt = decrypt;
        this.ensureKeys = ensureKeys;
    }

    /** Plain key for a version. Fails closed (IllegalStateException) when the version is missing. */
    byte[] key(int version) {
        return plain.computeIfAbsent(version, v -> decrypt.apply(keys.stream()
                .filter(k -> k.getVersion() == v).findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "HMAC key version " + v + " not found for project " + projectId))));
    }

    /** Version of the ACTIVE key, creating the project's first key if it has none. */
    int activeVersion() {
        if (keys.isEmpty()) {
            keys = ensureKeys.get();
        }
        return keys.stream().filter(k -> k.getState() == KeyState.ACTIVE).findFirst()
                .orElseThrow(() -> new IllegalStateException("No active HMAC key for project " + projectId))
                .getVersion();
    }
}
