package com.flipkart.grayskull.valuereuse;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/** HMAC fingerprint of one secret version's private part. Kept apart from secretData so revoking a version keeps it. */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "secretFingerprint")
@CompoundIndex(name = "secret_fp_version_idx", def = "{'secretId': 1, 'dataVersion': 1}", unique = true)
public class SecretFingerprintEntity {
    @Id
    private String id;
    private String secretId;
    private long dataVersion;
    private String fingerprint;
    private int keyVersion;
    private Instant createdAt;
}
