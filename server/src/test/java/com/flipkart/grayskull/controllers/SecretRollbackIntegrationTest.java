package com.flipkart.grayskull.controllers;

import com.flipkart.grayskull.BaseIntegrationTest;
import com.flipkart.grayskull.audit.AuditAction;
import com.flipkart.grayskull.audit.mysql.entity.AuditEntryRow;
import com.flipkart.grayskull.audit.mysql.repository.AuditEntryRowRepository;
import com.flipkart.grayskull.audit.relay.AuditOutboxRelayer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import static com.flipkart.grayskull.controllers.GrayskullUserRequestPostProcessor.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SecretRollbackIntegrationTest extends BaseIntegrationTest {

    private static final String ADMIN_USER = "admin";
    private static final String EDITOR_USER = "editor";
    private static final String TEST_PROJECT = "test-project";

    @Autowired
    private AuditEntryRowRepository auditEntryRowRepository;

    @Autowired
    private AuditOutboxRelayer relayer;

    private ResultActions performRollback(String projectId, String secretName, String body, String username) throws Exception {
        return mockMvc.perform(post("/v1/projects/{projectId}/secrets/{secretName}/rollback", projectId, secretName)
                .with(user(username))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private void createWithThreeVersions(String projectId, String secretName) throws Exception {
        performCreateSecret(projectId, secretName, "v1", ADMIN_USER).andExpect(status().isOk());
        performUpgradeSecret(projectId, secretName, "v2", ADMIN_USER).andExpect(status().isOk());
        performUpgradeSecret(projectId, secretName, "v3", ADMIN_USER).andExpect(status().isOk());
    }

    @Test
    void shouldRollbackAndNextUpgradeShouldSkipPastHighestVersion() throws Exception {
        final String projectId = "project-rollback";
        final String secretName = "db-pass";
        createWithThreeVersions(projectId, secretName);

        performRollback(projectId, secretName, "{\"targetVersion\":2}", ADMIN_USER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Successfully rolled back secret."))
                .andExpect(jsonPath("$.data.secretName").value(secretName))
                .andExpect(jsonPath("$.data.previousVersion").value(3))
                .andExpect(jsonPath("$.data.currentVersion").value(2))
                .andExpect(jsonPath("$.data.privatePart").doesNotExist());

        performReadSecretValue(projectId, secretName, ADMIN_USER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dataVersion").value(2))
                .andExpect(jsonPath("$.data.privatePart").value("v2"));

        // A heartbeat client still holding v3 must receive v2
        mockMvc.perform(post("/v1/secrets/batch")
                        .with(user(ADMIN_USER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"secrets\":[{\"projectId\":\"" + projectId + "\",\"secretName\":\"" + secretName + "\",\"lastKnownVersion\":3}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.updatedCount").value(1))
                .andExpect(jsonPath("$.data.updatedSecrets[0].dataVersion").value(2))
                .andExpect(jsonPath("$.data.updatedSecrets[0].privatePart").value("v2"));

        // v3 stays available for investigation
        mockMvc.perform(get("/v1/projects/{projectId}/secrets/{secretName}/versions/3", projectId, secretName)
                        .with(user(ADMIN_USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.privatePart").value("v3"));

        performUpgradeSecret(projectId, secretName, "v4", ADMIN_USER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dataVersion").value(4));

        // write audits reach MySQL through the outbox relayer
        relayer.tick();
        AuditEntryRow audit = auditEntryRowRepository.findAll().stream()
                .filter(e -> AuditAction.ROLLBACK_SECRET_DATA.name().equals(e.getAction()))
                .filter(e -> projectId.equals(e.getProjectId()))
                .findFirst().orElseThrow();
        assertThat(audit.getResourceName()).isEqualTo(secretName);
        assertThat(audit.getResourceVersion()).isEqualTo(2);
        assertThat(audit.getUserId()).isEqualTo(ADMIN_USER);
        assertThat(audit.getMetadata())
                .containsEntry("from", "3")
                .containsEntry("to", "2");
    }

    @Test
    void shouldReturnBadRequestForInvalidTargetVersion() throws Exception {
        final String projectId = "project-rollback-invalid";
        final String secretName = "db-pass";
        createWithThreeVersions(projectId, secretName);

        performRollback(projectId, secretName, "{\"targetVersion\":0}", ADMIN_USER).andExpect(status().isBadRequest());
        performRollback(projectId, secretName, "{\"targetVersion\":3}", ADMIN_USER).andExpect(status().isBadRequest());
        // A version that was never stored is 404, not 400
        performRollback(projectId, secretName, "{\"targetVersion\":4}", ADMIN_USER).andExpect(status().isNotFound());
        // Any stored version is allowed in either direction: 3 -> 1 -> 3
        performRollback(projectId, secretName, "{\"targetVersion\":1}", ADMIN_USER).andExpect(status().isOk());
        performRollback(projectId, secretName, "{\"targetVersion\":3}", ADMIN_USER).andExpect(status().isOk());
    }

    @Test
    void shouldReturnBadRequestWhenTargetVersionMissing() throws Exception {
        final String projectId = "project-rollback-required";
        final String secretName = "db-pass";
        createWithThreeVersions(projectId, secretName);

        performRollback(projectId, secretName, "{}", ADMIN_USER).andExpect(status().isBadRequest());
        mockMvc.perform(post("/v1/projects/{projectId}/secrets/{secretName}/rollback", projectId, secretName)
                        .with(user(ADMIN_USER)))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void shouldRejectRollbackOfMissingOrDeletedSecret() throws Exception {
        final String projectId = "project-rollback-missing";
        // Like other secret-scoped endpoints, a never-created secret is rejected by authz with 403
        performRollback(projectId, "nope", "{\"targetVersion\":1}", ADMIN_USER).andExpect(status().isForbidden());

        createWithThreeVersions(projectId, "deleted");
        performDeleteSecret(projectId, "deleted", ADMIN_USER).andExpect(status().isOk());
        performRollback(projectId, "deleted", "{\"targetVersion\":1}", ADMIN_USER).andExpect(status().isNotFound());
    }

    @Test
    void shouldReturnForbiddenWithoutRollbackPermission() throws Exception {
        final String secretName = "rollback-auth";
        createWithThreeVersions(TEST_PROJECT, secretName);

        performRollback(TEST_PROJECT, secretName, "{\"targetVersion\":1}", EDITOR_USER)
                .andExpect(status().isForbidden());
    }
}
