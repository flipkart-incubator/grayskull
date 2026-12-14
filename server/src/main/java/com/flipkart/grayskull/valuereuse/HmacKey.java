package com.flipkart.grayskull.valuereuse;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * One version of a project's HMAC key, embedded in the project document (field {@code hmacKeys}).
 * The key itself is stored encrypted; the plain key is never persisted.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class HmacKey {
    private int version;
    private String encryptedKey;
    /** Key used to encrypt {@link #encryptedKey}. */
    private String kmsKeyId;
    private KeyState state;
    private Instant createdAt;
}
