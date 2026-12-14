package com.flipkart.grayskull.valuereuse;

import org.junit.jupiter.api.Test;

import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SecretFingerprintServiceTest {

    private static final byte[] KEY = new byte[32];

    private final SecretFingerprintMongoRepository repo = mock();
    private final SecretFingerprintService service = new SecretFingerprintService(repo, mock(), mock());
    private final AtomicInteger decrypts = new AtomicInteger();

    private KeyRing ring(int... versions) {
        List<HmacKey> keys = java.util.Arrays.stream(versions)
                .mapToObj(v -> new HmacKey(v, "enc", "kms", KeyState.ACTIVE, null)).toList();
        return new KeyRing("p", keys, k -> {
            decrypts.incrementAndGet();
            return KEY.clone();
        }, List::of);
    }

    private void givenRow(int keyVersion, String fingerprint) {
        SecretFingerprintEntity row = SecretFingerprintEntity.builder().secretId("s1").dataVersion(2)
                .keyVersion(keyVersion).fingerprint(fingerprint).build();
        when(repo.findBySecretIdAndDataVersionIn(anyString(), anyCollection())).thenReturn(List.of(row));
    }

    private static String fp(String value) {
        return Base64.getEncoder().encodeToString(SecretFingerprintService.fingerprint(KEY, "s1", value));
    }

    @Test
    void rejectsMatch() {
        givenRow(1, fp("reused"));
        assertThatThrownBy(() -> service.checkNotReused(ring(1), "p", "name", "s1", 3, "reused"))
                .isInstanceOf(SecretValueReusedException.class);
    }

    @Test
    void allowsNewValue() {
        givenRow(1, fp("reused"));
        assertThatCode(() -> service.checkNotReused(ring(1), "p", "name", "s1", 3, "fresh"))
                .doesNotThrowAnyException();
    }

    @Test
    void missingKeyVersionFailsClosed() {
        givenRow(7, fp("x"));
        assertThatThrownBy(() -> service.checkNotReused(ring(1), "p", "name", "s1", 3, "y"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void malformedStoredFingerprintFailsClosedNot400() {
        givenRow(1, "not*base64");
        assertThatThrownBy(() -> service.checkNotReused(ring(1), "p", "name", "s1", 3, "y"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void checkThenRecordDecryptsKeyOnce() {
        givenRow(1, fp("old"));
        KeyRing keys = ring(1);
        service.checkNotReused(keys, "p", "name", "s1", 3, "new");
        service.record(keys, "s1", 4, "new");
        assertThat(decrypts).hasValue(1);
    }
}
