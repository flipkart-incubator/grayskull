package com.flipkart.grayskull.controllers;

import com.fasterxml.jackson.databind.JsonNode;
import com.flipkart.grayskull.BaseIntegrationTest;
import com.flipkart.grayskull.models.dto.request.CreateSecretRequest;
import com.flipkart.grayskull.models.dto.request.SecretDataPayload;
import com.flipkart.grayskull.spi.models.AuditEntry;
import com.flipkart.grayskull.spi.models.Secret;
import com.flipkart.grayskull.spi.repositories.AuditEntryRepository;
import com.flipkart.grayskull.spi.repositories.SecretRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.flipkart.grayskull.controllers.GrayskullUserRequestPostProcessor.user;
import static com.flipkart.grayskull.service.utils.SecretProviderConstants.PROVIDER_SELF;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RotationPolicyControllerIntegrationTest extends BaseIntegrationTest {

    private static final String URL = "/v1/rotation-policies";
    private static final String SUPERADMIN = "admin";
    private static final String PROJECT_ADMIN = "payments-admin";
    private static final String PROJECT = "payments";

    @Autowired
    private AuditEntryRepository auditEntryRepository;

    @Autowired
    private SecretRepository secretRepository;

    /** Unique secret type per test, so tests never see each other's policies. */
    private String secretType;

    @BeforeEach
    void setUp() {
        secretType = "TYPE_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    @Test
    void fullLifecycle_createUpdateFindDisableDestroy_withAuditTrail() throws Exception {
        createGlobal(30);
        String secretName = "db-" + secretType.toLowerCase();
        createSecret(secretName, "PROD");

        String policyId = id(create(PROJECT_ADMIN, projectPolicy(21, 3))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version", is(1)))
                .andExpect(jsonPath("$.scope", is("PROJECT")))
                .andExpect(jsonPath("$.secret_type", is(secretType)))
                .andExpect(jsonPath("$.metadata.environment", is("PROD")))
                .andExpect(jsonPath("$.project", is(PROJECT)))
                .andExpect(jsonPath("$.secret_name", nullValue()))
                .andExpect(jsonPath("$.state", is("ACTIVE")))
                .andExpect(jsonPath("$.created_by", is(PROJECT_ADMIN)))
                .andExpect(jsonPath("$.spec.schedule.max_lifetime_days", is(21)))
                .andExpect(jsonPath("$.spec.schedule.rotate_before_days", nullValue()))
                .andExpect(jsonPath("$.revoke.grace_days", is(3)))
                .andExpect(jsonPath("$.notify.pre_notify_days", nullValue())));

        Instant created = secretRepository.findByProjectIdAndName(PROJECT, secretName).map(Secret::getCreationTime).orElseThrow();

        patch(PROJECT_ADMIN, policyId, "{\"spec\": {\"schedule\": {\"max_lifetime_days\": 14, \"rotate_before_days\": null}}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version", is(2)))
                .andExpect(jsonPath("$.spec.schedule.max_lifetime_days", is(14)))
                .andExpect(jsonPath("$.revoke.grace_days", is(3)))
                .andExpect(jsonPath("$.affected_secrets", hasSize(1)))
                .andExpect(jsonPath("$.affected_secrets[0].name", is(secretName)))
                .andExpect(jsonPath("$.affected_secrets[0].hard_expiry_at", is(created.plus(Duration.ofDays(14)).toString())));

        mockMvc.perform(get(URL).param("secret_type", secretType).param("metadata.environment", "PROD").with(user(PROJECT_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policies[*].scope", containsInAnyOrder("GLOBAL", "PROJECT")));

        mockMvc.perform(delete(URL + "/{id}", policyId).with(user(PROJECT_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state", is("DISABLED")))
                .andExpect(jsonPath("$.version", is(3)))
                .andExpect(jsonPath("$.deleted_by", is(PROJECT_ADMIN)))
                .andExpect(jsonPath("$.deleted_at", notNullValue()))
                // falls back to the GLOBAL value once the PROJECT policy is disabled
                .andExpect(jsonPath("$.affected_secrets[0].hard_expiry_at", is(created.plus(Duration.ofDays(30)).toString())));

        patch(PROJECT_ADMIN, policyId, "{\"revoke\": {\"grace_days\": 2}}").andExpect(status().isNotFound());
        mockMvc.perform(delete(URL + "/{id}", policyId).with(user(PROJECT_ADMIN)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("INVALID_STATE")));
        mockMvc.perform(get(URL).param("secret_type", secretType).param("state", "DISABLED").with(user(PROJECT_ADMIN)))
                .andExpect(jsonPath("$.policies[*].policy_id", contains(policyId)));

        // a DISABLED policy still blocks a new one at the same scope
        create(PROJECT_ADMIN, projectPolicy(21, 3)).andExpect(status().isConflict());

        mockMvc.perform(delete(URL + "/{id}", policyId).param("destroy", "true").with(user(PROJECT_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policy_id", is(policyId)))
                .andExpect(jsonPath("$.destroyed", is(true)));
        mockMvc.perform(delete(URL + "/{id}", policyId).param("destroy", "true").with(user(PROJECT_ADMIN)))
                .andExpect(status().isNotFound());
        create(PROJECT_ADMIN, projectPolicy(21, 3)).andExpect(status().isOk());

        List<AuditEntry> audits = auditEntryRepository.findByFilters(Optional.of(PROJECT), Optional.of(policyId),
                        Optional.of("ROTATION_POLICY"), Optional.empty(), Optional.empty(), Optional.empty(), 0, 50)
                .stream()
                // the hard delete keeps the version of the soft delete, so order those two by action
                .sorted(Comparator.comparing(AuditEntry::getResourceVersion)
                        .thenComparing(audit -> "DESTROY_ROTATION_POLICY".equals(audit.getAction())))
                .toList();
        assertEquals(List.of("CREATE_ROTATION_POLICY", "UPDATE_ROTATION_POLICY", "DELETE_ROTATION_POLICY", "DESTROY_ROTATION_POLICY"),
                audits.stream().map(AuditEntry::getAction).toList());
        assertEquals(List.of(1, 2, 3, 3), audits.stream().map(AuditEntry::getResourceVersion).toList());
        audits.forEach(audit -> assertEquals(PROJECT_ADMIN, audit.getUserId()));

        JsonNode updateOld = objectMapper.readTree(audits.get(1).getMetadata().get("old"));
        JsonNode updateNew = objectMapper.readTree(audits.get(1).getMetadata().get("new"));
        assertEquals(21, updateOld.get("spec.schedule.max_lifetime_days").asInt());
        assertEquals(14, updateNew.get("spec.schedule.max_lifetime_days").asInt());
        assertEquals(2, updateNew.get("version").asInt());
        assertEquals(2, updateNew.size(), "only the changed field and the version are recorded");

        JsonNode deleteNew = objectMapper.readTree(audits.get(2).getMetadata().get("new"));
        assertEquals("DISABLED", deleteNew.get("state").asText());
        assertTrue(deleteNew.has("deleted_at"));
    }

    @Test
    void create_projectAdmin_cannotWriteGlobalOrOtherProjects() throws Exception {
        create(PROJECT_ADMIN, globalPolicy(30)).andExpect(status().isForbidden());
        create(PROJECT_ADMIN, """
                {"scope": "PROJECT", "secret_type": "%s", "metadata": {"environment": "PROD"}, "project": "other",
                 "spec": {"schedule": {"max_lifetime_days": 21}}}""".formatted(secretType))
                .andExpect(status().isForbidden());
        create("viewer", projectPolicy(21, 3)).andExpect(status().isForbidden());
    }

    @Test
    void create_aboveGlobalLifetime_needsSuperadmin() throws Exception {
        createGlobal(30);
        create(PROJECT_ADMIN, projectPolicy(45, 3))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("OUT_OF_LIMIT")));
        String policyId = id(create(SUPERADMIN, projectPolicy(45, 3)).andExpect(status().isOk()));

        // the project admin may lower it, but not raise it again
        patch(PROJECT_ADMIN, policyId, "{\"spec\": {\"schedule\": {\"max_lifetime_days\": 40}}}").andExpect(status().isOk());
        // raising above the GLOBAL value on update is superadmin only
        patch(PROJECT_ADMIN, policyId, "{\"spec\": {\"schedule\": {\"max_lifetime_days\": 50}}}")
                .andExpect(status().isForbidden());
        patch(SUPERADMIN, policyId, "{\"spec\": {\"schedule\": {\"max_lifetime_days\": 50}}}")
                .andExpect(status().isOk());
    }

    @Test
    void create_invalidValues_returnInvalidValue() throws Exception {
        createGlobal(30);
        // rotate_before_days (7, inherited) must be less than max_lifetime_days
        create(PROJECT_ADMIN, projectPolicy(7, 3)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("INVALID_VALUE")));
        create(PROJECT_ADMIN, projectPolicy(21, 0)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("INVALID_VALUE")));
        create(SUPERADMIN, "{\"scope\": \"TEAM\", \"secret_type\": \"%s\", \"metadata\": {\"environment\": \"PROD\"}}".formatted(secretType))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("INVALID_VALUE")));
        create(SUPERADMIN, "{\"scope\": \"GLOBAL\", \"secret_type\": \"%s\", \"metadata\": {\"environment\": \"NON_PROD\"}, \"spec\": {\"schedule\": {\"max_lifetime_days\": 30}}}".formatted(secretType))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("INVALID_VALUE")));
    }

    @Test
    void globalPolicies_cannotBeDeleted_andDuplicatesConflict() throws Exception {
        String globalId = createGlobal(30);
        create(SUPERADMIN, globalPolicy(30)).andExpect(status().isConflict());
        mockMvc.perform(delete(URL + "/{id}", globalId).with(user(SUPERADMIN)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("INVALID_STATE")));
        mockMvc.perform(delete(URL + "/{id}", globalId).param("destroy", "true").with(user(SUPERADMIN)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("INVALID_STATE")));
        patch(PROJECT_ADMIN, globalId, "{\"revoke\": {\"enabled\": true, \"grace_days\": 2}}").andExpect(status().isForbidden());

        // GLOBAL policies belong to no project, so their audit entries have no projectId
        patch(SUPERADMIN, globalId, "{\"revoke\": {\"enabled\": true, \"grace_days\": 5}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.affected_secrets").doesNotExist());
        List<AuditEntry> audits = auditEntryRepository.findByFilters(Optional.empty(), Optional.of(globalId),
                Optional.of("ROTATION_POLICY"), Optional.empty(), Optional.empty(), Optional.empty(), 0, 10);
        assertEquals(2, audits.size());
        audits.forEach(audit -> assertNull(audit.getProjectId()));
    }

    @Test
    void secretPolicies_overrideOneSecret_andCannotOverlap() throws Exception {
        createGlobal(30);
        create(PROJECT_ADMIN, secretPolicy("[\"a\", \"b\"]")).andExpect(status().isOk())
                .andExpect(jsonPath("$.secret_name", contains("a", "b")));
        create(PROJECT_ADMIN, secretPolicy("\"b\"")).andExpect(status().isConflict());
        mockMvc.perform(get(URL).param("secret_type", secretType).param("secret_name", "b").with(user(PROJECT_ADMIN)))
                .andExpect(jsonPath("$.policies", hasSize(1)))
                .andExpect(jsonPath("$.policies[0].scope", is("SECRET")));
    }

    @Test
    void find_projectAdmin_seesGlobalAndOwnProjectsOnly() throws Exception {
        createGlobal(30);
        create(PROJECT_ADMIN, projectPolicy(21, 3)).andExpect(status().isOk());
        create(SUPERADMIN, """
                {"scope": "PROJECT", "secret_type": "%s", "metadata": {"environment": "PROD"}, "project": "other",
                 "spec": {"schedule": {"max_lifetime_days": 21}}}""".formatted(secretType)).andExpect(status().isOk());

        mockMvc.perform(get(URL).param("secret_type", secretType).with(user(PROJECT_ADMIN)))
                .andExpect(jsonPath("$.policies[*].project", containsInAnyOrder(nullValue(), is(PROJECT))));
        mockMvc.perform(get(URL).param("secret_type", secretType).with(user(SUPERADMIN)))
                .andExpect(jsonPath("$.policies", hasSize(3)));
        // "metadata." without a key is ignored; other metadata keys filter
        mockMvc.perform(get(URL).param("secret_type", secretType).param("metadata.", "x")
                        .param("metadata.environment", "NON_PROD").with(user(SUPERADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policies", hasSize(0)));
    }

    @Test
    void find_isPagedWithOffsetAndLimit() throws Exception {
        createGlobal(30);
        create(PROJECT_ADMIN, projectPolicy(21, 3)).andExpect(status().isOk());
        create(SUPERADMIN, """
                {"scope": "PROJECT", "secret_type": "%s", "metadata": {"environment": "PROD"}, "project": "other",
                 "spec": {"schedule": {"max_lifetime_days": 21}}}""".formatted(secretType)).andExpect(status().isOk());

        // superadmin: paged in the query
        mockMvc.perform(get(URL).param("secret_type", secretType).param("limit", "2").with(user(SUPERADMIN)))
                .andExpect(jsonPath("$.policies", hasSize(2)))
                .andExpect(jsonPath("$.total", is(3)));
        mockMvc.perform(get(URL).param("secret_type", secretType).param("offset", "2").param("limit", "2")
                        .with(user(SUPERADMIN)))
                .andExpect(jsonPath("$.policies", hasSize(1)))
                .andExpect(jsonPath("$.total", is(3)));
        // project admin with a project: paged in the query
        mockMvc.perform(get(URL).param("secret_type", secretType).param("project", PROJECT).param("limit", "1")
                        .with(user(PROJECT_ADMIN)))
                .andExpect(jsonPath("$.policies", hasSize(1)))
                .andExpect(jsonPath("$.total", is(2)));
        // project admin without a project: paged after the authz filter
        mockMvc.perform(get(URL).param("secret_type", secretType).param("offset", "1").param("limit", "1")
                        .with(user(PROJECT_ADMIN)))
                .andExpect(jsonPath("$.policies", hasSize(1)))
                .andExpect(jsonPath("$.total", is(2)));
        mockMvc.perform(get(URL).param("secret_type", secretType).param("offset", "5").with(user(PROJECT_ADMIN)))
                .andExpect(jsonPath("$.policies", hasSize(0)))
                .andExpect(jsonPath("$.total", is(2)));

        mockMvc.perform(get(URL).param("limit", "0").with(user(SUPERADMIN))).andExpect(status().isBadRequest());
        mockMvc.perform(get(URL).param("limit", "101").with(user(SUPERADMIN))).andExpect(status().isBadRequest());
        mockMvc.perform(get(URL).param("offset", "-1").with(user(SUPERADMIN))).andExpect(status().isBadRequest());
    }

    @Test
    void find_defaultsToTenPerPage_acceptsLimit100_andPagesDisabledPolicies() throws Exception {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            ids.add(id(create(PROJECT_ADMIN, secretPolicy("\"s" + i + "\"")).andExpect(status().isOk())));
        }

        mockMvc.perform(get(URL).param("secret_type", secretType).with(user(SUPERADMIN)))
                .andExpect(jsonPath("$.policies", hasSize(10)))
                .andExpect(jsonPath("$.total", is(11)));
        mockMvc.perform(get(URL).param("secret_type", secretType).param("limit", "100").with(user(SUPERADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policies", hasSize(11)));
        // past the end, paged in the query
        mockMvc.perform(get(URL).param("secret_type", secretType).param("project", PROJECT).param("offset", "20")
                        .with(user(PROJECT_ADMIN)))
                .andExpect(jsonPath("$.policies", hasSize(0)))
                .andExpect(jsonPath("$.total", is(11)));

        mockMvc.perform(delete(URL + "/{id}", ids.get(0)).with(user(PROJECT_ADMIN))).andExpect(status().isOk());
        mockMvc.perform(delete(URL + "/{id}", ids.get(1)).with(user(PROJECT_ADMIN))).andExpect(status().isOk());
        mockMvc.perform(get(URL).param("secret_type", secretType).param("project", PROJECT).param("state", "DISABLED")
                        .param("limit", "1").with(user(PROJECT_ADMIN)))
                .andExpect(jsonPath("$.policies", hasSize(1)))
                .andExpect(jsonPath("$.policies[0].state", is("DISABLED")))
                .andExpect(jsonPath("$.total", is(2)));
        mockMvc.perform(get(URL).param("secret_type", secretType).param("project", PROJECT).with(user(PROJECT_ADMIN)))
                .andExpect(jsonPath("$.total", is(9)));
    }

    @Test
    void find_withProject_returnsGlobalAndThatProject_forItsAdminOnly() throws Exception {
        createGlobal(30);
        create(PROJECT_ADMIN, projectPolicy(21, 3)).andExpect(status().isOk());
        create(SUPERADMIN, """
                {"scope": "PROJECT", "secret_type": "%s", "metadata": {"environment": "PROD"}, "project": "other",
                 "spec": {"schedule": {"max_lifetime_days": 21}}}""".formatted(secretType)).andExpect(status().isOk());

        mockMvc.perform(get(URL).param("secret_type", secretType).param("project", PROJECT).with(user(PROJECT_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policies[*].scope", containsInAnyOrder("GLOBAL", "PROJECT")))
                .andExpect(jsonPath("$.policies[*].project", containsInAnyOrder(nullValue(), is(PROJECT))));
        mockMvc.perform(get(URL).param("secret_type", secretType).param("scope", "GLOBAL").param("project", PROJECT)
                        .with(user(PROJECT_ADMIN)))
                .andExpect(jsonPath("$.policies[*].scope", contains("GLOBAL")));
        mockMvc.perform(get(URL).param("secret_type", secretType).param("project", "other").with(user(PROJECT_ADMIN)))
                .andExpect(status().isForbidden());
    }

    @Test
    void find_callerWithoutPoliciesRead_isForbidden() throws Exception {
        createGlobal(30);
        create(PROJECT_ADMIN, projectPolicy(21, 3)).andExpect(status().isOk());

        mockMvc.perform(get(URL).param("secret_type", secretType).with(user("viewer")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(URL).param("secret_type", secretType).param("project", PROJECT).with(user("viewer")))
                .andExpect(status().isForbidden());
        // GLOBAL only and no project: nothing shows the caller is an admin
        mockMvc.perform(get(URL).param("secret_type", secretType).param("scope", "GLOBAL").with(user(PROJECT_ADMIN)))
                .andExpect(status().isForbidden());
    }

    @Test
    void disableParent_thatWouldBreakChild_isRejected() throws Exception {
        createGlobal(30);
        String projectId = id(create(PROJECT_ADMIN, """
                {"scope": "PROJECT", "secret_type": "%s", "metadata": {"environment": "PROD"}, "project": "%s",
                 "notify": {"pre_notify_days": 14}}""".formatted(secretType, PROJECT)).andExpect(status().isOk()));
        // valid while the PROJECT policy gives pre_notify_days 14
        create(PROJECT_ADMIN, secretRotateBefore(12)).andExpect(status().isOk());

        // disabling the PROJECT policy would drop pre_notify_days to the GLOBAL 10, which is not > 12
        mockMvc.perform(delete(URL + "/{id}", projectId).with(user(PROJECT_ADMIN)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("INVALID_VALUE")))
                .andExpect(jsonPath("$.message", containsString("SECRET policy")));
        mockMvc.perform(get(URL).param("secret_type", secretType).param("scope", "PROJECT").param("project", PROJECT)
                        .with(user(PROJECT_ADMIN)))
                .andExpect(jsonPath("$.policies[0].policy_id", is(projectId)))
                .andExpect(jsonPath("$.policies[0].state", is("ACTIVE")))
                .andExpect(jsonPath("$.policies[0].version", is(1)));

        // lowering it below the child's rotate_before_days is rejected the same way
        patch(PROJECT_ADMIN, projectId, "{\"notify\": {\"pre_notify_days\": 11}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("INVALID_VALUE")));
    }

    @Test
    void changeGlobal_thatWouldBreakChild_isRejected() throws Exception {
        String globalId = createGlobal(30);
        create(SUPERADMIN, """
                {"scope": "PROJECT", "secret_type": "%s", "metadata": {"environment": "PROD"}, "project": "%s",
                 "spec": {"schedule": {"rotate_before_days": 8}}}""".formatted(secretType, PROJECT)).andExpect(status().isOk());

        // the PROJECT policy inherits max_lifetime_days; 8 would no longer be below it
        patch(SUPERADMIN, globalId, "{\"spec\": {\"schedule\": {\"max_lifetime_days\": 8, \"rotate_before_days\": 7}}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("INVALID_VALUE")))
                .andExpect(jsonPath("$.message", containsString("PROJECT policy")));
        patch(SUPERADMIN, globalId, "{\"spec\": {\"schedule\": {\"max_lifetime_days\": 20, \"rotate_before_days\": 7}}}")
                .andExpect(status().isOk());
    }

    @Test
    void createParent_thatWouldBreakChild_isRejected() throws Exception {
        createGlobal(30);
        // valid against GLOBAL: rotate_before 9 < pre_notify 10
        create(PROJECT_ADMIN, secretRotateBefore(9)).andExpect(status().isOk());

        create(PROJECT_ADMIN, """
                {"scope": "PROJECT", "secret_type": "%s", "metadata": {"environment": "PROD"}, "project": "%s",
                 "notify": {"pre_notify_days": 9}}""".formatted(secretType, PROJECT))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("INVALID_VALUE")));
    }

    private String secretRotateBefore(int rotateBefore) {
        return """
                {"scope": "SECRET", "secret_type": "%s", "metadata": {"environment": "PROD"}, "project": "%s",
                 "secret_name": ["db"], "spec": {"schedule": {"rotate_before_days": %d}}}""".formatted(secretType, PROJECT, rotateBefore);
    }

    @Test
    void create_aboveNarrowerGlobal_isOutOfLimit() throws Exception {
        createGlobal(30);
        create(SUPERADMIN, """
                {"scope": "GLOBAL", "secret_type": "%s", "metadata": {"environment": "PROD", "tier": "critical"},
                 "spec": {"schedule": {"max_lifetime_days": 15, "rotate_before_days": 7}},
                 "revoke": {"enabled": true, "grace_days": 7},
                 "notify": {"pre_notify_days": 10, "upload_reminder": 5}}""".formatted(secretType)).andExpect(status().isOk());

        // 20 is below the {environment: PROD} GLOBAL (30) but would also apply to critical secrets (15)
        create(PROJECT_ADMIN, projectPolicy(20, 3))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("OUT_OF_LIMIT")))
                .andExpect(jsonPath("$.message", containsString("15")));
        create(PROJECT_ADMIN, projectPolicy(15, 3)).andExpect(status().isOk());
    }

    @Test
    void affectedSecrets_onlyListSecretsThePolicyAppliesTo() throws Exception {
        createGlobal(30);
        String suffix = secretType.toLowerCase();
        createSecret("plain-" + suffix, Map.of("type", secretType, "environment", "PROD"));
        createSecret("critical-" + suffix, Map.of("type", secretType, "environment", "PROD", "tier", "critical"));
        createSecret("nonprod-" + suffix, Map.of("type", secretType, "environment", "NON_PROD"));
        createSecret("othertype-" + suffix, Map.of("type", secretType + "_X", "environment", "PROD"));

        String broadId = id(create(PROJECT_ADMIN, projectPolicy(21, 3)).andExpect(status().isOk()));
        String narrowId = id(create(PROJECT_ADMIN, """
                {"scope": "PROJECT", "secret_type": "%s", "metadata": {"environment": "PROD", "tier": "critical"},
                 "project": "%s", "spec": {"schedule": {"max_lifetime_days": 14}}}""".formatted(secretType, PROJECT))
                .andExpect(status().isOk()));

        // the critical secret resolves to the narrower PROJECT policy, so only the plain one counts for the broad one
        patch(PROJECT_ADMIN, broadId, "{\"revoke\": {\"grace_days\": 2}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.affected_secrets[*].name", contains("plain-" + suffix)))
                .andExpect(jsonPath("$.affected_secrets_truncated").doesNotExist());
        patch(PROJECT_ADMIN, narrowId, "{\"revoke\": {\"grace_days\": 2}}")
                .andExpect(jsonPath("$.affected_secrets[*].name", contains("critical-" + suffix)));

        // disabling the narrow one lists the secret it applied to, now expiring under the broad one (21 days)
        Instant created = secretRepository.findByProjectIdAndName(PROJECT, "critical-" + suffix)
                .map(Secret::getCreationTime).orElseThrow();
        mockMvc.perform(delete(URL + "/{id}", narrowId).with(user(PROJECT_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.affected_secrets[*].name", contains("critical-" + suffix)))
                .andExpect(jsonPath("$.affected_secrets[0].hard_expiry_at", is(created.plus(Duration.ofDays(21)).toString())));
    }

    @Test
    void effectivePolicy_showsMergedValuesAndSources() throws Exception {
        String globalId = createGlobal(30);
        String projectId = id(create(PROJECT_ADMIN, projectPolicy(21, 3)).andExpect(status().isOk()));
        String secretName = "eff-" + secretType.toLowerCase();
        createSecret(secretName, "PROD");
        String url = "/v1/projects/{projectId}/secrets/{secretName}/rotation-policy";

        mockMvc.perform(get(url, PROJECT, secretName).with(user(SUPERADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.max_lifetime_days", is(21)))
                .andExpect(jsonPath("$.rotate_before_days", is(7)))
                .andExpect(jsonPath("$.revoke_enabled", is(true)))
                .andExpect(jsonPath("$.grace_days", is(3)))
                .andExpect(jsonPath("$.pre_notify_days", is(10)))
                .andExpect(jsonPath("$.upload_reminder", is(5)))
                .andExpect(jsonPath("$.sources['spec.schedule.max_lifetime_days']", is(projectId)))
                .andExpect(jsonPath("$.sources['spec.schedule.rotate_before_days']", is(globalId)))
                .andExpect(jsonPath("$.sources['revoke.grace_days']", is(projectId)));

        // needs secrets.read.metadata on the secret, which the policy-only admin does not have
        mockMvc.perform(get(url, PROJECT, secretName).with(user(PROJECT_ADMIN))).andExpect(status().isForbidden());
        mockMvc.perform(get(url, PROJECT, "missing-" + secretName).with(user(SUPERADMIN))).andExpect(status().isNotFound());
    }

    @Test
    void withoutGlobal_unsetFieldsStayEmpty_untilAGlobalIsCreated() throws Exception {
        // GLOBAL policies only come from the API; until one exists, nothing fills the fields lower policies leave unset
        String projectId = id(create(PROJECT_ADMIN, projectPolicy(21, 3)).andExpect(status().isOk()));
        String secretName = "noglobal-" + secretType.toLowerCase();
        createSecret(secretName, "PROD");
        String url = "/v1/projects/{projectId}/secrets/{secretName}/rotation-policy";

        mockMvc.perform(get(url, PROJECT, secretName).with(user(SUPERADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.max_lifetime_days", is(21)))
                .andExpect(jsonPath("$.grace_days", is(3)))
                .andExpect(jsonPath("$.rotate_before_days", nullValue()))
                .andExpect(jsonPath("$.revoke_enabled", nullValue()))
                .andExpect(jsonPath("$.pre_notify_days", nullValue()))
                .andExpect(jsonPath("$.upload_reminder", nullValue()))
                .andExpect(jsonPath("$.sources.length()", is(2)))
                .andExpect(jsonPath("$.sources['spec.schedule.max_lifetime_days']", is(projectId)))
                .andExpect(jsonPath("$.sources['revoke.grace_days']", is(projectId)));

        // once a GLOBAL policy is created, the project policy inherits the fields it does not set
        String globalId = createGlobal(30);
        mockMvc.perform(get(url, PROJECT, secretName).with(user(SUPERADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.max_lifetime_days", is(21)))
                .andExpect(jsonPath("$.rotate_before_days", is(7)))
                .andExpect(jsonPath("$.revoke_enabled", is(true)))
                .andExpect(jsonPath("$.pre_notify_days", is(10)))
                .andExpect(jsonPath("$.upload_reminder", is(5)))
                .andExpect(jsonPath("$.sources['spec.schedule.rotate_before_days']", is(globalId)));
    }

    @Test
    void withoutAnyPolicy_effectivePolicyIsEmpty() throws Exception {
        String secretName = "nopolicy-" + secretType.toLowerCase();
        createSecret(secretName, "PROD");

        mockMvc.perform(get("/v1/projects/{projectId}/secrets/{secretName}/rotation-policy", PROJECT, secretName)
                        .with(user(SUPERADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.max_lifetime_days", nullValue()))
                .andExpect(jsonPath("$.sources.length()", is(0)));
    }

    @Test
    void effectivePolicy_errors() throws Exception {
        String url = "/v1/projects/{projectId}/secrets/{secretName}/rotation-policy";
        String typed = "typed-" + secretType.toLowerCase();
        String untyped = "untyped-" + secretType.toLowerCase();
        createSecret(typed, "PROD");
        createSecret(untyped, Map.of("environment", "PROD"));

        // needs secrets.read.metadata on the secret: policies.* alone is not enough, and a viewer of another project
        // has nothing here
        mockMvc.perform(get(url, PROJECT, typed).with(user(PROJECT_ADMIN))).andExpect(status().isForbidden());
        mockMvc.perform(get(url, PROJECT, typed).with(user("viewer"))).andExpect(status().isForbidden());

        // missing secret, and a secret with no type in its provider metadata
        mockMvc.perform(get(url, PROJECT, "missing-" + typed).with(user(SUPERADMIN))).andExpect(status().isNotFound());
        mockMvc.perform(get(url, PROJECT, untyped).with(user(SUPERADMIN)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", containsString("no secret type")));
    }

    @Test
    void update_withStaleVersion_conflicts() throws Exception {
        createGlobal(30);
        String policyId = id(create(PROJECT_ADMIN, projectPolicy(21, 3)));
        patch(PROJECT_ADMIN, policyId, "{\"version\": 5, \"revoke\": {\"grace_days\": 2}}").andExpect(status().isConflict());
        patch(PROJECT_ADMIN, policyId, "{\"version\": 1, \"revoke\": {\"grace_days\": 2}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version", is(2)))
                .andExpect(jsonPath("$.spec.schedule.max_lifetime_days", is(21)));
    }

    @Test
    void create_invalidKeys_returnInvalidValue() throws Exception {
        String prod = "{\"environment\": \"PROD\"}";
        List<String> bodies = List.of(
                // secret_type and metadata are required
                "{\"scope\": \"PROJECT\", \"metadata\": %s, \"project\": \"%s\"}".formatted(prod, PROJECT),
                "{\"scope\": \"PROJECT\", \"secret_type\": \"%s\", \"project\": \"%s\"}".formatted(secretType, PROJECT),
                "{\"scope\": \"PROJECT\", \"secret_type\": \"%s\", \"metadata\": {}, \"project\": \"%s\"}".formatted(secretType, PROJECT),
                // metadata keys may not hold '.' or start with '$', and values may not be blank
                "{\"scope\": \"PROJECT\", \"secret_type\": \"%s\", \"metadata\": {\"a.b\": \"x\"}, \"project\": \"%s\"}".formatted(secretType, PROJECT),
                "{\"scope\": \"PROJECT\", \"secret_type\": \"%s\", \"metadata\": {\"$where\": \"x\"}, \"project\": \"%s\"}".formatted(secretType, PROJECT),
                "{\"scope\": \"PROJECT\", \"secret_type\": \"%s\", \"metadata\": {\"environment\": \" \"}, \"project\": \"%s\"}".formatted(secretType, PROJECT),
                // project and secret_name must fit the scope
                "{\"scope\": \"GLOBAL\", \"secret_type\": \"%s\", \"metadata\": %s, \"project\": \"%s\"}".formatted(secretType, prod, PROJECT),
                "{\"scope\": \"GLOBAL\", \"secret_type\": \"%s\", \"metadata\": %s, \"secret_name\": [\"a\"]}".formatted(secretType, prod),
                "{\"scope\": \"PROJECT\", \"secret_type\": \"%s\", \"metadata\": %s}".formatted(secretType, prod),
                "{\"scope\": \"PROJECT\", \"secret_type\": \"%s\", \"metadata\": %s, \"project\": \"%s\", \"secret_name\": [\"a\"]}".formatted(secretType, prod, PROJECT),
                "{\"scope\": \"SECRET\", \"secret_type\": \"%s\", \"metadata\": %s, \"project\": \"%s\"}".formatted(secretType, prod, PROJECT),
                "{\"scope\": \"SECRET\", \"secret_type\": \"%s\", \"metadata\": %s, \"project\": \"%s\", \"secret_name\": [\"a\", \" \"]}".formatted(secretType, prod, PROJECT),
                "{\"scope\": \"SECRET\", \"secret_type\": \"%s\", \"metadata\": %s, \"project\": \"%s\", \"secret_name\": [\"a\", \"a\"]}".formatted(secretType, prod, PROJECT));
        for (String body : bodies) {
            create(SUPERADMIN, body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code", is("INVALID_VALUE")));
        }
        // nothing was stored
        mockMvc.perform(get(URL).param("secret_type", secretType).with(user(SUPERADMIN)))
                .andExpect(jsonPath("$.total", is(0)));
    }

    @Test
    void create_valuesBelowTheMinimum_returnInvalidValue() throws Exception {
        createGlobal(30);
        List<String> fields = List.of(
                "\"spec\": {\"schedule\": {\"max_lifetime_days\": 0}}",
                "\"spec\": {\"schedule\": {\"rotate_before_days\": -1}}",
                "\"revoke\": {\"enabled\": false, \"grace_days\": -1}",
                "\"notify\": {\"pre_notify_days\": -1}",
                "\"notify\": {\"upload_reminder\": -1}");
        for (String field : fields) {
            create(PROJECT_ADMIN, """
                    {"scope": "PROJECT", "secret_type": "%s", "metadata": {"environment": "PROD"}, "project": "%s", %s}"""
                    .formatted(secretType, PROJECT, field))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code", is("INVALID_VALUE")))
                    .andExpect(jsonPath("$.message", containsString("must be at least")));
        }
        // pre_notify_days must be greater than rotate_before_days
        create(PROJECT_ADMIN, """
                {"scope": "PROJECT", "secret_type": "%s", "metadata": {"environment": "PROD"}, "project": "%s",
                 "spec": {"schedule": {"rotate_before_days": 5}}, "notify": {"pre_notify_days": 5}}"""
                .formatted(secretType, PROJECT))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("INVALID_VALUE")))
                .andExpect(jsonPath("$.message", containsString("pre_notify_days")));
    }

    @Test
    void malformedBody_isUnprocessable() throws Exception {
        create(SUPERADMIN, "{\"scope\": \"GLOBAL\",").andExpect(status().isUnprocessableEntity());
        create(SUPERADMIN, """
                {"scope": "GLOBAL", "secret_type": "%s", "metadata": {"environment": "PROD"},
                 "spec": {"schedule": {"max_lifetime_days": "thirty"}}}""".formatted(secretType))
                .andExpect(status().isUnprocessableEntity());
        String globalId = createGlobal(30);
        patch(SUPERADMIN, globalId, "{\"version\": ").andExpect(status().isUnprocessableEntity());
    }

    @Test
    void updateAndDelete_byUsersWithoutRightsOnTheProject_areForbidden() throws Exception {
        createGlobal(30);
        String paymentsId = id(create(PROJECT_ADMIN, projectPolicy(21, 3)).andExpect(status().isOk()));
        String otherId = id(create(SUPERADMIN, """
                {"scope": "PROJECT", "secret_type": "%s", "metadata": {"environment": "PROD"}, "project": "other",
                 "spec": {"schedule": {"max_lifetime_days": 21}}}""".formatted(secretType)).andExpect(status().isOk()));

        // an admin of payments has no rights on a policy of another project
        patch(PROJECT_ADMIN, otherId, "{\"revoke\": {\"grace_days\": 2}}").andExpect(status().isForbidden());
        mockMvc.perform(delete(URL + "/{id}", otherId).with(user(PROJECT_ADMIN))).andExpect(status().isForbidden());

        // a viewer has no policy rights on payments
        patch("viewer", paymentsId, "{\"revoke\": {\"grace_days\": 2}}").andExpect(status().isForbidden());
        mockMvc.perform(delete(URL + "/{id}", paymentsId).with(user("viewer"))).andExpect(status().isForbidden());

        // destroy is checked the same way once the policy is DISABLED
        mockMvc.perform(delete(URL + "/{id}", otherId).with(user(SUPERADMIN))).andExpect(status().isOk());
        mockMvc.perform(delete(URL + "/{id}", otherId).param("destroy", "true").with(user(PROJECT_ADMIN)))
                .andExpect(status().isForbidden());

        // nothing changed on the payments policy
        mockMvc.perform(get(URL).param("secret_type", secretType).param("scope", "PROJECT").param("project", PROJECT)
                        .with(user(PROJECT_ADMIN)))
                .andExpect(jsonPath("$.policies[0].version", is(1)))
                .andExpect(jsonPath("$.policies[0].state", is("ACTIVE")));
    }

    @Test
    void unknownPolicyId_isNotFound() throws Exception {
        String unknown = "pol_" + UUID.randomUUID().toString().replace("-", "");
        patch(SUPERADMIN, unknown, "{\"revoke\": {\"grace_days\": 2}}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", containsString(unknown)));
        mockMvc.perform(delete(URL + "/{id}", unknown).with(user(SUPERADMIN))).andExpect(status().isNotFound());
        mockMvc.perform(delete(URL + "/{id}", unknown).param("destroy", "true").with(user(SUPERADMIN)))
                .andExpect(status().isNotFound());
    }

    @Test
    void destroy_activePolicy_isInvalidState() throws Exception {
        createGlobal(30);
        String projectId = id(create(PROJECT_ADMIN, projectPolicy(21, 3)).andExpect(status().isOk()));
        String secretId = id(create(PROJECT_ADMIN, secretPolicy("[\"db\"]")).andExpect(status().isOk()));

        for (String policyId : List.of(projectId, secretId)) {
            mockMvc.perform(delete(URL + "/{id}", policyId).param("destroy", "true").with(user(PROJECT_ADMIN)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code", is("INVALID_STATE")))
                    .andExpect(jsonPath("$.message", containsString("soft-delete")));
        }
        // both are still there and ACTIVE, next to the GLOBAL policy
        mockMvc.perform(get(URL).param("secret_type", secretType).param("project", PROJECT).with(user(PROJECT_ADMIN)))
                .andExpect(jsonPath("$.total", is(3)));
    }

    @Test
    void updateGlobal_thatUnsetsAField_isRejected() throws Exception {
        String globalId = createGlobal(30);
        // spec is replaced as a whole, so this drops rotate_before_days
        patch(SUPERADMIN, globalId, "{\"spec\": {\"schedule\": {\"max_lifetime_days\": 30}}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("INVALID_VALUE")))
                .andExpect(jsonPath("$.message", containsString("rotate_before_days")));
        patch(SUPERADMIN, globalId, "{\"revoke\": {\"enabled\": null, \"grace_days\": 7}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("revoke.enabled")));
        mockMvc.perform(get(URL).param("secret_type", secretType).with(user(SUPERADMIN)))
                .andExpect(jsonPath("$.policies[0].version", is(1)))
                .andExpect(jsonPath("$.policies[0].spec.schedule.rotate_before_days", is(7)));
    }

    @Test
    void find_unknownScopeOrState_isInvalidValue() throws Exception {
        mockMvc.perform(get(URL).param("scope", "TEAM").with(user(SUPERADMIN)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("INVALID_VALUE")));
        mockMvc.perform(get(URL).param("state", "DELETED").with(user(SUPERADMIN)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("INVALID_VALUE")));
        // values are not case sensitive
        mockMvc.perform(get(URL).param("scope", "global").param("state", "disabled").with(user(SUPERADMIN)))
                .andExpect(status().isOk());
    }

    @Test
    void secretPolicy_affectedSecrets_areTheNamedSecretsThatExist() throws Exception {
        createGlobal(30);
        String name = "named-" + secretType.toLowerCase();
        createSecret(name, "PROD");
        Instant created = secretRepository.findByProjectIdAndName(PROJECT, name).map(Secret::getCreationTime).orElseThrow();
        // "missing" has no secret, so it is not listed
        String policyId = id(create(PROJECT_ADMIN, """
                {"scope": "SECRET", "secret_type": "%s", "metadata": {"environment": "PROD"}, "project": "%s",
                 "secret_name": ["%s", "missing"], "spec": {"schedule": {"max_lifetime_days": 10}}}"""
                .formatted(secretType, PROJECT, name)).andExpect(status().isOk()));

        patch(PROJECT_ADMIN, policyId, "{\"revoke\": {\"grace_days\": 2}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.affected_secrets[*].name", contains(name)))
                .andExpect(jsonPath("$.affected_secrets[0].hard_expiry_at", is(created.plus(Duration.ofDays(10)).toString())));
        // after the delete the secret falls back to the GLOBAL 30 days
        mockMvc.perform(delete(URL + "/{id}", policyId).with(user(PROJECT_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.affected_secrets[*].name", contains(name)))
                .andExpect(jsonPath("$.affected_secrets[0].hard_expiry_at", is(created.plus(Duration.ofDays(30)).toString())));
    }

    private String createGlobal(int maxLifetime) throws Exception {
        return id(create(SUPERADMIN, globalPolicy(maxLifetime)).andExpect(status().isOk()));
    }

    private String globalPolicy(int maxLifetime) {
        return """
                {"scope": "GLOBAL", "secret_type": "%s", "metadata": {"environment": "PROD"},
                 "spec": {"schedule": {"max_lifetime_days": %d, "rotate_before_days": 7}},
                 "revoke": {"enabled": true, "grace_days": 7},
                 "notify": {"pre_notify_days": 10, "upload_reminder": 5}}""".formatted(secretType, maxLifetime);
    }

    private String projectPolicy(int maxLifetime, int graceDays) {
        return """
                {"scope": "PROJECT", "secret_type": "%s", "metadata": {"environment": "PROD"}, "project": "%s",
                 "secret_name": null,
                 "spec": {"schedule": {"max_lifetime_days": %d, "rotate_before_days": null}},
                 "revoke": {"enabled": null, "grace_days": %d},
                 "notify": {"pre_notify_days": null, "upload_reminder": null}}""".formatted(secretType, PROJECT, maxLifetime, graceDays);
    }

    private String secretPolicy(String secretNameJson) {
        return """
                {"scope": "SECRET", "secret_type": "%s", "metadata": {"environment": "PROD"}, "project": "%s",
                 "secret_name": %s, "notify": {"pre_notify_days": 14}}""".formatted(secretType, PROJECT, secretNameJson);
    }

    private void createSecret(String name, String environment) throws Exception {
        createSecret(name, Map.of("type", secretType, "environment", environment));
    }

    private void createSecret(String name, Map<String, Object> providerMeta) throws Exception {
        CreateSecretRequest request = new CreateSecretRequest();
        request.setName(name);
        request.setProvider(PROVIDER_SELF);
        request.setProviderMeta(providerMeta);
        request.setData(new SecretDataPayload("public", "private"));
        mockMvc.perform(post("/v1/projects/{projectId}/secrets", PROJECT)
                        .with(user(SUPERADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());
    }

    private ResultActions create(String username, String body) throws Exception {
        return mockMvc.perform(post(URL).with(user(username)).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions patch(String username, String policyId, String body) throws Exception {
        return mockMvc.perform(patchRequest(policyId).with(user(username))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder patchRequest(String policyId) {
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(URL + "/{id}", policyId);
    }

    private String id(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString()).get("policy_id").asText();
    }
}
