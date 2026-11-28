package com.flipkart.grayskull.service.utils;

import com.flipkart.grayskull.models.dto.rotation.EffectiveRotationPolicy;
import com.flipkart.grayskull.spi.RotationPolicySupport;
import com.flipkart.grayskull.spi.models.enums.PolicyScope;
import com.flipkart.grayskull.spi.models.enums.PolicyState;
import com.flipkart.grayskull.spi.models.rotation.NotifyConfig;
import com.flipkart.grayskull.spi.models.rotation.PolicySpec;
import com.flipkart.grayskull.spi.models.rotation.RevokeConfig;
import com.flipkart.grayskull.spi.models.rotation.RotationPolicy;
import com.flipkart.grayskull.spi.models.rotation.Schedule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.flipkart.grayskull.models.dto.rotation.EffectiveRotationPolicy.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RotationPolicyResolverTest {

    private static final String DB = "DB_CREDENTIALS";
    private static final Map<String, String> PROD = Map.of("environment", "PROD");
    private static final Map<String, String> SECRET_META = Map.of("environment", "PROD", "type", DB);

    private RotationPolicySupport support;
    private RotationPolicyResolver resolver;

    @BeforeEach
    void setUp() {
        support = mock(RotationPolicySupport.class);
        when(support.globalDefaults()).thenReturn(List.of());
        resolver = new RotationPolicyResolver(support);
    }

    @Test
    void resolve_mergesSecretOverProjectOverGlobal_andRecordsSources() {
        RotationPolicy global = policy("g", PolicyScope.GLOBAL, null, null, PROD, 30, 7, true, 7, 10, 5);
        RotationPolicy project = policy("p", PolicyScope.PROJECT, "payments", null, PROD, 21, null, null, 3, null, null);
        RotationPolicy secret = policy("s", PolicyScope.SECRET, "payments", List.of("payments-db"), PROD, null, null, null, null, 14, null);

        EffectiveRotationPolicy effective = resolver.resolve(List.of(global, project, secret), DB, "payments", "payments-db", SECRET_META);

        assertEquals(21, effective.maxLifetimeDays());
        assertEquals(7, effective.rotateBeforeDays());
        assertEquals(true, effective.revokeEnabled());
        assertEquals(3, effective.graceDays());
        assertEquals(14, effective.preNotifyDays());
        assertEquals(5, effective.uploadReminder());
        assertEquals("p", effective.sources().get(MAX_LIFETIME_DAYS));
        assertEquals("g", effective.sources().get(ROTATE_BEFORE_DAYS));
        assertEquals("s", effective.sources().get(PRE_NOTIFY_DAYS));
        assertEquals("p", effective.sources().get(GRACE_DAYS));
    }

    @Test
    void resolve_ignoresPoliciesOfOtherSecretsProjectsMetadataAndDisabledOnes() {
        RotationPolicy global = policy("g", PolicyScope.GLOBAL, null, null, PROD, 30, 7, true, 7, 10, 5);
        RotationPolicy nonProdGlobal = policy("g-np", PolicyScope.GLOBAL, null, null, Map.of("environment", "NON_PROD"), 60, 7, true, 7, 10, 5);
        RotationPolicy otherProject = policy("p2", PolicyScope.PROJECT, "other", null, PROD, 10, null, null, null, null, null);
        RotationPolicy otherSecret = policy("s2", PolicyScope.SECRET, "payments", List.of("other-db"), PROD, 11, null, null, null, null, null);
        RotationPolicy disabled = policy("p3", PolicyScope.PROJECT, "payments", null, PROD, 12, null, null, null, null, null);
        disabled.setState(PolicyState.DISABLED);

        EffectiveRotationPolicy effective = resolver.resolve(List.of(nonProdGlobal, global, otherProject, otherSecret, disabled),
                DB, "payments", "payments-db", SECRET_META);

        assertEquals(30, effective.maxLifetimeDays());
        assertEquals("g", effective.sources().get(MAX_LIFETIME_DAYS));
    }

    @Test
    void resolve_prefersPolicyWithMoreMatchingMetadata() {
        RotationPolicy broad = policy("broad", PolicyScope.GLOBAL, null, null, PROD, 30, 7, true, 7, 10, 5);
        RotationPolicy narrow = policy("narrow", PolicyScope.GLOBAL, null, null, Map.of("environment", "PROD", "type", DB), 20, 7, true, 7, 10, 5);

        EffectiveRotationPolicy effective = resolver.resolve(List.of(broad, narrow), DB, "payments", "x", SECRET_META);

        assertEquals(20, effective.maxLifetimeDays());
    }

    @Test
    void resolve_fallsBackToBuiltInGlobalDefaults() {
        RotationPolicy builtIn = policy("pol_global_db_prod", PolicyScope.GLOBAL, null, null, PROD, 30, 7, true, 7, 10, 5);
        when(support.globalDefaults()).thenReturn(List.of(builtIn));

        EffectiveRotationPolicy effective = resolver.resolve(List.of(), DB, "payments", "x", SECRET_META);

        assertEquals(30, effective.maxLifetimeDays());
        assertEquals("pol_global_db_prod", effective.sources().get(MAX_LIFETIME_DAYS));
    }

    @Test
    void resolve_withNothingMatching_returnsNulls() {
        EffectiveRotationPolicy effective = resolver.resolve(List.of(), DB, "payments", "x", SECRET_META);

        assertNull(effective.maxLifetimeDays());
        assertTrue(effective.sources().isEmpty());
    }

    @Test
    void parentChain_ofSecretPolicy_isProjectThenGlobal() {
        RotationPolicy global = policy("g", PolicyScope.GLOBAL, null, null, PROD, 30, 7, true, 7, 10, 5);
        RotationPolicy project = policy("p", PolicyScope.PROJECT, "payments", null, PROD, 21, null, null, 3, null, null);
        RotationPolicy secret = policy("s", PolicyScope.SECRET, "payments", List.of("a", "b"), PROD, null, null, null, null, 14, null);

        assertEquals(List.of(project, global), resolver.parentChain(List.of(global, project), secret));
        assertEquals(List.of(global), resolver.parentChain(List.of(global, project), project));
        assertEquals(List.of(), resolver.parentChain(List.of(global, project), global));
    }

    @Test
    void metadataMatches_requiresEveryPolicyEntry() {
        assertTrue(RotationPolicyResolver.metadataMatches(PROD, SECRET_META));
        assertFalse(RotationPolicyResolver.metadataMatches(Map.of("environment", "NON_PROD"), SECRET_META));
        assertFalse(RotationPolicyResolver.metadataMatches(PROD, null));
        assertTrue(RotationPolicyResolver.metadataMatches(null, SECRET_META));
    }

    @Test
    void metadataOverlaps_whenSharedKeysAgree() {
        assertTrue(RotationPolicyResolver.metadataOverlaps(PROD, Map.of("environment", "PROD", "tier", "critical")));
        assertTrue(RotationPolicyResolver.metadataOverlaps(Map.of("tier", "critical"), PROD));
        assertFalse(RotationPolicyResolver.metadataOverlaps(PROD, Map.of("environment", "NON_PROD")));
    }

    @Test
    void globalsOverlapping_includesNarrowerGlobalsAndDefaultsWithoutStoredTwin() {
        RotationPolicy prod = policy("g", PolicyScope.GLOBAL, null, null, PROD, 30, 7, true, 7, 10, 5);
        RotationPolicy critical = policy("g-c", PolicyScope.GLOBAL, null, null, Map.of("environment", "PROD", "tier", "critical"), 15, 7, true, 7, 10, 5);
        RotationPolicy nonProd = policy("g-np", PolicyScope.GLOBAL, null, null, Map.of("environment", "NON_PROD"), 60, 7, true, 7, 10, 5);
        RotationPolicy prodDefault = policy("d", PolicyScope.GLOBAL, null, null, PROD, 30, 7, true, 7, 10, 5);
        when(support.globalDefaults()).thenReturn(List.of(prodDefault));

        assertEquals(List.of(prod, critical), resolver.globalsOverlapping(List.of(prod, critical, nonProd), DB, PROD));
        assertEquals(List.of(critical, prodDefault), resolver.globalsOverlapping(List.of(critical, nonProd), DB, PROD));
    }

    @Test
    void globalsOverlapping_ignoresOtherScopesTypesAndDisabledPolicies() {
        RotationPolicy prod = policy("g", PolicyScope.GLOBAL, null, null, PROD, 30, 7, true, 7, 10, 5);
        RotationPolicy project = policy("p", PolicyScope.PROJECT, "payments", null, PROD, 10, null, null, null, null, null);
        RotationPolicy otherType = policy("g-other", PolicyScope.GLOBAL, null, null, PROD, 5, 1, true, 7, 10, 5);
        otherType.setSecretType("API_KEY");
        RotationPolicy disabled = policy("g-off", PolicyScope.GLOBAL, null, null, PROD, 5, 1, true, 7, 10, 5);
        disabled.setState(PolicyState.DISABLED);

        assertEquals(List.of(prod), resolver.globalsOverlapping(List.of(prod, project, otherType, disabled), DB, PROD));
    }

    @Test
    void metadataHelpers_handleMissingMaps() {
        assertTrue(RotationPolicyResolver.metadataMatches(Map.of(), SECRET_META));
        assertTrue(RotationPolicyResolver.metadataOverlaps(null, PROD));
        assertTrue(RotationPolicyResolver.metadataOverlaps(PROD, null));
    }

    @Test
    void secretPolicies_needTheSecretName() {
        RotationPolicy named = policy("s", PolicyScope.SECRET, "payments", List.of("db"), PROD, 5, null, null, null, null, null);
        RotationPolicy unnamed = policy("s2", PolicyScope.SECRET, "payments", null, PROD, 6, null, null, null, null, null);

        assertNull(resolver.resolve(List.of(named, unnamed), DB, "payments", null, SECRET_META).maxLifetimeDays());
        assertNull(resolver.resolve(List.of(named, unnamed), DB, "payments", "other", SECRET_META).maxLifetimeDays());
        assertEquals(5, resolver.resolve(List.of(named, unnamed), DB, "payments", "db", SECRET_META).maxLifetimeDays());
    }

    @Test
    void merge_treatsMissingGroupsAsUnset() {
        RotationPolicy empty = RotationPolicy.builder().policyId("e").build();
        RotationPolicy noSchedule = RotationPolicy.builder().policyId("n").spec(new PolicySpec()).build();
        RotationPolicy full = policy("f", PolicyScope.GLOBAL, null, null, PROD, 30, 7, true, 7, 10, 5);

        EffectiveRotationPolicy effective = resolver.merge(List.of(empty, noSchedule, full));

        assertEquals(30, effective.maxLifetimeDays());
        assertEquals(5, effective.uploadReminder());
        assertEquals("f", effective.sources().get(MAX_LIFETIME_DAYS));
    }

    static RotationPolicy policy(String id, PolicyScope scope, String project, List<String> secretNames,
                                 Map<String, String> metadata, Integer maxLifetime, Integer rotateBefore,
                                 Boolean revokeEnabled, Integer grace, Integer preNotify, Integer uploadReminder) {
        return RotationPolicy.builder()
                .policyId(id)
                .version(1L)
                .scope(scope)
                .secretType(DB)
                .metadata(metadata)
                .project(project)
                .secretName(secretNames)
                .state(PolicyState.ACTIVE)
                .spec(new PolicySpec(new Schedule(maxLifetime, rotateBefore)))
                .revoke(new RevokeConfig(revokeEnabled, grace))
                .notify(new NotifyConfig(preNotify, uploadReminder))
                .build();
    }
}
