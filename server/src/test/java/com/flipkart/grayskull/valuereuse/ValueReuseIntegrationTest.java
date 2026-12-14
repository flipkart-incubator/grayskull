package com.flipkart.grayskull.valuereuse;

import com.flipkart.grayskull.BaseIntegrationTest;
import com.flipkart.grayskull.entities.ProjectEntity;
import com.flipkart.grayskull.entities.SecretEntity;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;

import static com.flipkart.grayskull.controllers.GrayskullUserRequestPostProcessor.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ValueReuseIntegrationTest extends BaseIntegrationTest {

    private static final String USER = "admin";

    @Autowired
    private MongoTemplate mongoTemplate;

    private String secretId(String projectId, String name) {
        return mongoTemplate.findOne(Query.query(Criteria.where("projectId").is(projectId).and("name").is(name)),
                SecretEntity.class).getId();
    }

    private long fingerprintRows(String projectId, String name) throws Exception {
        String id = secretId(projectId, name);
        return mongoTemplate.count(Query.query(Criteria.where("secretId").is(id)), SecretFingerprintEntity.class);
    }

    @Test
    void rejectsLastThreeValuesAndKeepsAtMostThreeRows() throws Exception {
        String p = "reuse-p1", n = "s1";
        performCreateSecret(p, n, "v1", USER).andExpect(status().isOk());
        performUpgradeSecret(p, n, "v2", USER).andExpect(status().isOk());
        performUpgradeSecret(p, n, "v3", USER).andExpect(status().isOk());

        for (String reused : new String[]{"v3", "v2", "v1"}) {
            performUpgradeSecret(p, n, reused, USER)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("SECRET_VALUE_REUSED"));
        }
        // rejected upgrades leave the current version untouched
        performReadSecretValue(p, n, USER).andExpect(jsonPath("$.data.dataVersion").value(3));

        performUpgradeSecret(p, n, "v4", USER).andExpect(status().isOk());
        assertThat(fingerprintRows(p, n)).isEqualTo(3);
        // v1 is now older than N-2 so it may be used again
        performUpgradeSecret(p, n, "v1", USER).andExpect(status().isOk());
        assertThat(fingerprintRows(p, n)).isEqualTo(3);
    }

    @Test
    void sameValueInDifferentSecretsIsAllowed() throws Exception {
        performCreateSecret("reuse-p2", "a", "same", USER).andExpect(status().isOk());
        performCreateSecret("reuse-p2", "b", "same", USER).andExpect(status().isOk());
    }

    @Test
    void oldFingerprintsStillCheckedAfterKeyRotation() throws Exception {
        String p = "reuse-p3", n = "s";
        performCreateSecret(p, n, "old-value", USER).andExpect(status().isOk());
        mockMvc.perform(post("/v1/projects/{projectId}/hmac-keys/rotate", p).with(user(USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.keyVersion").value(2));
        performUpgradeSecret(p, n, "new-value", USER).andExpect(status().isOk());

        performUpgradeSecret(p, n, "old-value", USER).andExpect(status().isBadRequest());
        performUpgradeSecret(p, n, "new-value", USER).andExpect(status().isBadRequest());

        ProjectEntity project = mongoTemplate.findById(p, ProjectEntity.class);
        assertThat(project.getHmacKeys()).extracting(HmacKey::getVersion).containsExactly(1, 2);
        assertThat(project.getHmacKeys()).extracting(HmacKey::getState)
                .containsExactly(KeyState.RETIRED, KeyState.ACTIVE);
    }

    @Test
    void destroyRemovesFingerprints() throws Exception {
        String p = "reuse-p4", n = "s";
        performCreateSecret(p, n, "v1", USER).andExpect(status().isOk());
        String id = secretId(p, n);
        performDeleteSecret(p, n, USER).andExpect(status().isOk());
        performDestroySecret(p, n, USER).andExpect(status().isOk());
        assertThat(mongoTemplate.count(Query.query(Criteria.where("secretId").is(id)), SecretFingerprintEntity.class))
                .isZero();
    }

    @Test
    void concurrentFirstRequestsInExistingProjectAllSucceedWithOneKey() throws Exception {
        String p = "reuse-p5";
        // Create every collection first: implicit collection creation inside concurrent transactions conflicts.
        performCreateSecret("reuse-warmup", "w", "w", USER).andExpect(status().isOk());
        mongoTemplate.insert(ProjectEntity.builder().id(p).kmsKeyId(null).build());
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Integer>> calls = IntStream.range(0, 8)
                    .<Callable<Integer>>mapToObj(i -> () -> performCreateSecret(p, "s" + i, "v" + i, USER)
                            .andReturn().getResponse().getStatus())
                    .toList();
            for (Future<Integer> result : pool.invokeAll(calls)) {
                assertThat(result.get()).isEqualTo(200);
            }
        } finally {
            pool.shutdown();
        }
        assertThat(mongoTemplate.findById(p, ProjectEntity.class).getHmacKeys()).hasSize(1);
    }

    @Test
    void rotateUnknownProjectIs404() throws Exception {
        mockMvc.perform(post("/v1/projects/{projectId}/hmac-keys/rotate", "reuse-missing").with(user(USER)))
                .andExpect(status().isNotFound());
    }
}
