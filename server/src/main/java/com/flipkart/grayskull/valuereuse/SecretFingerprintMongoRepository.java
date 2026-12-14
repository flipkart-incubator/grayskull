package com.flipkart.grayskull.valuereuse;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Collection;
import java.util.List;

public interface SecretFingerprintMongoRepository extends MongoRepository<SecretFingerprintEntity, String> {
    List<SecretFingerprintEntity> findBySecretIdAndDataVersionIn(String secretId, Collection<Long> versions);

    void deleteBySecretIdAndDataVersionLessThan(String secretId, long dataVersion);

    void deleteAllBySecretId(String secretId);
}
