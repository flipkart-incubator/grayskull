package com.flipkart.grayskull.service.impl;

import com.flipkart.grayskull.audit.RotationPolicyAuditor;
import com.flipkart.grayskull.authz.RotationPolicyAuthorizer;
import com.flipkart.grayskull.exception.ErrorCodeException;
import com.flipkart.grayskull.exception.NotFoundException;
import com.flipkart.grayskull.mappers.RotationPolicyMapperImpl;
import com.flipkart.grayskull.models.dto.rotation.AffectedSecret;
import com.flipkart.grayskull.models.dto.rotation.CreateRotationPolicyRequest;
import com.flipkart.grayskull.models.dto.rotation.ListRotationPoliciesResponse;
import com.flipkart.grayskull.models.dto.rotation.PolicySpecDto;
import com.flipkart.grayskull.models.dto.rotation.RevokeConfigDto;
import com.flipkart.grayskull.models.dto.rotation.RotationPolicyResponse;
import com.flipkart.grayskull.models.dto.rotation.ScheduleDto;
import com.flipkart.grayskull.models.dto.rotation.UpdateRotationPolicyRequest;
import com.flipkart.grayskull.service.utils.RotationPolicyResolver;
import com.flipkart.grayskull.service.utils.RotationPolicyValidator;
import com.flipkart.grayskull.spi.models.Secret;
import com.flipkart.grayskull.spi.models.enums.LifecycleState;
import com.flipkart.grayskull.spi.models.enums.PolicyScope;
import com.flipkart.grayskull.spi.models.enums.PolicyState;
import com.flipkart.grayskull.spi.models.rotation.NotifyConfig;
import com.flipkart.grayskull.spi.models.rotation.PolicySpec;
import com.flipkart.grayskull.spi.models.rotation.RevokeConfig;
import com.flipkart.grayskull.spi.models.rotation.RotationPolicy;
import com.flipkart.grayskull.spi.models.rotation.Schedule;
import com.flipkart.grayskull.spi.repositories.RotationPolicyRepository;
import com.flipkart.grayskull.spi.repositories.SecretRepository;
import com.flipkart.grayskull.spimpl.rotation.DefaultRotationPolicySupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RotationPolicyServiceImplTest {

    private static final String TYPE = "DB";
    private static final String PROJECT = "payments";
    private static final Map<String, String> PROD = Map.of("environment", "PROD");

    private final RotationPolicyRepository repository = mock(RotationPolicyRepository.class);
    private final SecretRepository secretRepository = mock(SecretRepository.class);
    private final RotationPolicyAuthorizer authorizer = mock(RotationPolicyAuthorizer.class);
    private final RotationPolicyAuditor auditor = mock(RotationPolicyAuditor.class);
    private final DefaultRotationPolicySupport support = new DefaultRotationPolicySupport();
    private RotationPolicyServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new RotationPolicyServiceImpl(repository, secretRepository, new RotationPolicyMapperImpl(),
                new RotationPolicyValidator(support), new RotationPolicyResolver(), authorizer, auditor, support);
        when(repository.insert(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(repository.replace(any(), anyLong())).thenAnswer(invocation -> invocation.getArgument(0));
        when(repository.findActiveCandidates(any(), any())).thenReturn(List.of());
        when(repository.find(any(), any(), any(), any(), any(), any())).thenReturn(List.of());
    }

    @Test
    void create_fillsMissingSpecAndSchedule() {
        RotationPolicyResponse noSpec = service.createPolicy(createRequest(null));
        assertNotNull(noSpec.getSpec().getSchedule());

        RotationPolicyResponse noSchedule = service.createPolicy(createRequest(new PolicySpecDto(null)));
        assertNotNull(noSchedule.getSpec().getSchedule());
    }

    @Test
    void create_withoutAnyGlobal_skipsTheLimitCheck() {
        RotationPolicyResponse response = service.createPolicy(createRequest(new PolicySpecDto(new ScheduleDto(400, null))));
        assertEquals(400, response.getSpec().getSchedule().getMaxLifetimeDays());
        verify(authorizer, never()).isSuperadmin(anyString());
    }

    @Test
    void create_aboveGlobal_bySuperadmin_isAllowed() {
        when(repository.findActiveCandidates(TYPE, PROJECT)).thenReturn(List.of(global("g", 30, 7, 10)));
        when(authorizer.isSuperadmin(RotationPolicyAuthorizer.CREATE)).thenReturn(true);

        assertEquals(45, service.createPolicy(createRequest(new PolicySpecDto(new ScheduleDto(45, null))))
                .getSpec().getSchedule().getMaxLifetimeDays());
    }

    @Test
    void update_aboveGlobal_byProjectAdmin_isForbiddenOnlyWhenRaised() {
        RotationPolicy existing = project("p", 40);
        when(repository.findById("p")).thenReturn(Optional.of(existing));
        when(repository.findActiveCandidates(TYPE, PROJECT)).thenReturn(List.of(global("g", 30, 7, 10), existing));

        // lowering, still above the GLOBAL value: allowed
        assertEquals(35, service.updatePolicy("p", maxLifetime(35)).getSpec().getSchedule().getMaxLifetimeDays());
        // raising above the GLOBAL value: superadmin only
        assertThrows(AccessDeniedException.class, () -> service.updatePolicy("p", maxLifetime(45)));
        when(authorizer.isSuperadmin(RotationPolicyAuthorizer.UPDATE)).thenReturn(true);
        assertEquals(45, service.updatePolicy("p", maxLifetime(45)).getSpec().getSchedule().getMaxLifetimeDays());
    }

    @Test
    void update_onlyRechecksChildrenThatInheritFromThePolicy() {
        RotationPolicy parent = project("p", 21);
        RotationPolicy otherProject = secretPolicy("s-other", "other", PROD, 20);
        RotationPolicy otherMetadata = secretPolicy("s-np", PROJECT, Map.of("environment", "NON_PROD"), 20);
        RotationPolicy global = global("g", 30, 7, 10);
        when(repository.findById("p")).thenReturn(Optional.of(parent));
        when(repository.findActiveCandidates(TYPE, PROJECT)).thenReturn(List.of(global, parent, otherProject, otherMetadata));
        when(secretRepository.findActiveByProviderMeta(any(), any(), anyInt())).thenReturn(List.of());

        // both SECRET policies have rotate_before_days 20, which would be invalid under max 14, but neither inherits
        assertDoesNotThrow(() -> service.updatePolicy("p", maxLifetime(14)));
    }

    @Test
    void updateGlobal_rechecksChildrenAcrossProjects() {
        RotationPolicy global = global("g", 30, 7, 10);
        RotationPolicy child = secretPolicy("s", "any-project", PROD, 20);
        when(repository.findById("g")).thenReturn(Optional.of(global));
        when(repository.find(null, TYPE, null, null, null, PolicyState.ACTIVE)).thenReturn(List.of(global, child));
        when(repository.findActiveCandidates(TYPE, null)).thenReturn(List.of(global));

        ErrorCodeException e = assertThrows(ErrorCodeException.class, () -> service.updatePolicy("g",
                UpdateRotationPolicyRequest.builder().spec(new PolicySpecDto(new ScheduleDto(20, 7))).build()));
        assertTrue(e.getReason().contains("SECRET policy s of project any-project"));
    }

    @Test
    void updateSecretPolicy_listsItsNamedSecrets() {
        RotationPolicy policy = secretPolicy("s", PROJECT, PROD, null);
        policy.setSecretName(List.of("db", "gone"));
        when(repository.findById("s")).thenReturn(Optional.of(policy));
        when(repository.findActiveCandidates(TYPE, PROJECT)).thenReturn(List.of(global("g", 30, 7, 10), policy));
        Instant rotated = Instant.parse("2026-11-01T00:00:00Z");
        when(secretRepository.findByProjectIdAndNameAndState(PROJECT, "db", LifecycleState.ACTIVE))
                .thenReturn(Optional.of(secret("db", null, rotated)));
        when(secretRepository.findByProjectIdAndNameAndState(PROJECT, "gone", LifecycleState.ACTIVE)).thenReturn(Optional.empty());

        RotationPolicyResponse response = service.updatePolicy("s", UpdateRotationPolicyRequest.builder()
                .revoke(new RevokeConfigDto(null, 2)).build());

        // expiry counts from the last rotation, not from creation
        assertEquals(List.of(new AffectedSecret("db", rotated.plus(Duration.ofDays(30)))), response.getAffectedSecrets());
        assertNull(response.getAffectedSecretsTruncated());
    }

    @Test
    void affectedSecrets_areCappedAndMayHaveNoExpiry() {
        RotationPolicy policy = project("p", null);
        when(repository.findById("p")).thenReturn(Optional.of(policy));
        when(repository.findActiveCandidates(TYPE, PROJECT)).thenReturn(List.of(policy));
        List<Secret> secrets = new ArrayList<>(IntStream.range(0, RotationPolicyServiceImpl.MAX_AFFECTED_SECRETS + 1)
                .mapToObj(i -> secret("s" + i, null, null)).toList());
        when(secretRepository.findActiveByProviderMeta(eq(PROJECT), eq(Map.of("type", TYPE, "environment", "PROD")),
                eq(RotationPolicyServiceImpl.MAX_AFFECTED_SECRETS + 1))).thenReturn(secrets);

        RotationPolicyResponse response = service.updatePolicy("p", UpdateRotationPolicyRequest.builder()
                .revoke(new RevokeConfigDto(null, 2)).build());

        assertEquals(RotationPolicyServiceImpl.MAX_AFFECTED_SECRETS, response.getAffectedSecrets().size());
        assertTrue(response.getAffectedSecretsTruncated());
        // no activation time and no max_lifetime_days: no expiry
        assertNull(response.getAffectedSecrets().get(0).hardExpiryAt());
    }

    @Test
    void affectedSecret_withActivationButNoLifetime_hasNoExpiry() {
        RotationPolicy policy = project("p", null);
        when(repository.findById("p")).thenReturn(Optional.of(policy));
        when(repository.findActiveCandidates(TYPE, PROJECT)).thenReturn(List.of(policy));
        when(secretRepository.findActiveByProviderMeta(any(), any(), anyInt()))
                .thenReturn(List.of(secret("s", Instant.now(), null)));

        assertNull(service.updatePolicy("p", UpdateRotationPolicyRequest.builder().build())
                .getAffectedSecrets().get(0).hardExpiryAt());
    }

    @Test
    void findPolicies_superadmin_pagesInTheRepository() {
        when(authorizer.isSuperadmin(RotationPolicyAuthorizer.READ)).thenReturn(true);
        when(repository.find(null, TYPE, null, null, null, PolicyState.ACTIVE, 10, 5))
                .thenReturn(List.of(base("p1", PolicyScope.PROJECT, "other", PROD).build()));
        when(repository.count(null, TYPE, null, null, null, PolicyState.ACTIVE)).thenReturn(11L);

        ListRotationPoliciesResponse page = service.findPolicies(null, TYPE, null, null, null, null, 10, 5);

        assertEquals(List.of("p1"), page.policies().stream().map(RotationPolicyResponse::getPolicyId).toList());
        assertEquals(11L, page.total());
        verify(authorizer, never()).check(any(), any(), any());
    }

    @Test
    void findPolicies_superadminWithProject_isStillCheckedOnTheProject() {
        when(authorizer.isSuperadmin(RotationPolicyAuthorizer.READ)).thenReturn(true);
        doThrow(new AccessDeniedException("no")).when(authorizer)
                .check(PolicyScope.PROJECT, "fabc", RotationPolicyAuthorizer.READ);

        assertThrows(AccessDeniedException.class,
                () -> service.findPolicies(null, TYPE, null, "fabc", null, null, 0, 10));
        verify(repository, never()).find(any(), any(), any(), any(), any(), any(), anyInt(), anyInt());
        verify(repository, never()).count(any(), any(), any(), any(), any(), any());
    }

    @Test
    void findPolicies_withProject_checksAccessBeforeQuerying() {
        doThrow(new AccessDeniedException("no")).when(authorizer)
                .check(PolicyScope.PROJECT, "other", RotationPolicyAuthorizer.READ);

        assertThrows(AccessDeniedException.class,
                () -> service.findPolicies(null, TYPE, null, "other", null, "DISABLED", 0, 10));
        verify(repository, never()).find(any(), any(), any(), any(), any(), any(), anyInt(), anyInt());
        verify(repository, never()).count(any(), any(), any(), any(), any(), any());

        when(repository.find(null, TYPE, null, PROJECT, null, PolicyState.DISABLED, 0, 10)).thenReturn(List.of());
        when(repository.count(null, TYPE, null, PROJECT, null, PolicyState.DISABLED)).thenReturn(0L);
        assertEquals(0L, service.findPolicies(null, TYPE, null, PROJECT, null, "DISABLED", 0, 10).total());
        verify(authorizer).check(PolicyScope.PROJECT, PROJECT, RotationPolicyAuthorizer.READ);
    }

    @Test
    void findPolicies_withoutProject_pagesAfterTheAuthzFilter() {
        RotationPolicy global = base("g", PolicyScope.GLOBAL, null, PROD).build();
        RotationPolicy own1 = base("a", PolicyScope.PROJECT, PROJECT, PROD).build();
        RotationPolicy other = base("b", PolicyScope.PROJECT, "other", PROD).build();
        RotationPolicy own2 = base("c", PolicyScope.SECRET, PROJECT, PROD).secretName(List.of("db")).build();
        when(repository.find(null, TYPE, null, null, null, PolicyState.ACTIVE)).thenReturn(List.of(global, own1, other, own2));
        when(authorizer.canAccess(PolicyScope.PROJECT, PROJECT, RotationPolicyAuthorizer.READ)).thenReturn(true);

        ListRotationPoliciesResponse page = service.findPolicies(null, TYPE, null, null, null, null, 1, 5);

        assertEquals(List.of("a", "c"), page.policies().stream().map(RotationPolicyResponse::getPolicyId).toList());
        assertEquals(3L, page.total());
        // each project is checked once
        verify(authorizer).canAccess(PolicyScope.PROJECT, PROJECT, RotationPolicyAuthorizer.READ);
        verify(authorizer).canAccess(PolicyScope.PROJECT, "other", RotationPolicyAuthorizer.READ);
        verify(repository, never()).find(any(), any(), any(), any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    void findPolicies_withoutProject_andNoProjectAccess_isForbidden() {
        when(repository.find(null, TYPE, null, null, null, PolicyState.ACTIVE)).thenReturn(List.of(
                base("g", PolicyScope.GLOBAL, null, PROD).build(),
                base("b", PolicyScope.PROJECT, "other", PROD).build()));

        assertThrows(AccessDeniedException.class, () -> service.findPolicies(null, TYPE, null, null, null, null, 0, 10));
    }

    @Test
    void disable_unknownPolicy_isNotFound() {
        when(repository.findById("missing")).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.disablePolicy("missing"));
    }

    @Test
    void effectivePolicy_needsAnActiveSecretWithAType() {
        when(secretRepository.findByProjectIdAndNameAndState(PROJECT, "missing", LifecycleState.ACTIVE)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.getEffectivePolicy(PROJECT, "missing"));

        when(secretRepository.findByProjectIdAndNameAndState(PROJECT, "untyped", LifecycleState.ACTIVE))
                .thenReturn(Optional.of(Secret.builder().name("untyped").projectId(PROJECT).providerMeta(Map.of()).build()));
        NotFoundException e = assertThrows(NotFoundException.class, () -> service.getEffectivePolicy(PROJECT, "untyped"));
        assertTrue(e.getReason().contains("no secret type"));
    }

    private static CreateRotationPolicyRequest createRequest(PolicySpecDto spec) {
        return CreateRotationPolicyRequest.builder().scope("PROJECT").secretType(TYPE).metadata(PROD).project(PROJECT)
                .spec(spec).build();
    }

    private static UpdateRotationPolicyRequest maxLifetime(int days) {
        return UpdateRotationPolicyRequest.builder().spec(new PolicySpecDto(new ScheduleDto(days, null))).build();
    }

    private static RotationPolicy global(String id, int maxLifetime, int rotateBefore, int preNotify) {
        return base(id, PolicyScope.GLOBAL, null, PROD)
                .spec(new PolicySpec(new Schedule(maxLifetime, rotateBefore)))
                .revoke(new RevokeConfig(true, 7))
                .notify(new NotifyConfig(preNotify, 5))
                .build();
    }

    private static RotationPolicy project(String id, Integer maxLifetime) {
        return base(id, PolicyScope.PROJECT, PROJECT, PROD)
                .spec(new PolicySpec(new Schedule(maxLifetime, null)))
                .revoke(new RevokeConfig())
                .notify(new NotifyConfig())
                .build();
    }

    private static RotationPolicy secretPolicy(String id, String project, Map<String, String> metadata, Integer rotateBefore) {
        return base(id, PolicyScope.SECRET, project, metadata)
                .secretName(List.of("db"))
                .spec(new PolicySpec(new Schedule(null, rotateBefore)))
                .revoke(new RevokeConfig())
                .notify(new NotifyConfig(25, null))
                .build();
    }

    private static RotationPolicy.RotationPolicyBuilder<?, ?> base(String id, PolicyScope scope, String project,
                                                                  Map<String, String> metadata) {
        return RotationPolicy.builder().policyId(id).version(1L).scope(scope).secretType(TYPE).metadata(metadata)
                .project(project).state(PolicyState.ACTIVE);
    }

    private static Secret secret(String name, Instant created, Instant lastRotated) {
        return Secret.builder().name(name).projectId(PROJECT).creationTime(created).lastRotated(lastRotated)
                .providerMeta(Map.of("type", TYPE, "environment", "PROD")).build();
    }
}
