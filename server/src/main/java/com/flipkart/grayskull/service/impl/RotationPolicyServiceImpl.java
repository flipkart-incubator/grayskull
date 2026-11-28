package com.flipkart.grayskull.service.impl;

import com.flipkart.grayskull.audit.AuditConstants;
import com.flipkart.grayskull.audit.RotationPolicyAuditor;
import com.flipkart.grayskull.authz.RotationPolicyAuthorizer;
import com.flipkart.grayskull.entities.RotationPolicyEntity;
import com.flipkart.grayskull.exception.AlreadyExistsException;
import com.flipkart.grayskull.exception.NotFoundException;
import com.flipkart.grayskull.mappers.RotationPolicyMapper;
import com.flipkart.grayskull.models.dto.rotation.AffectedSecret;
import com.flipkart.grayskull.models.dto.rotation.CreateRotationPolicyRequest;
import com.flipkart.grayskull.models.dto.rotation.DestroyRotationPolicyResponse;
import com.flipkart.grayskull.models.dto.rotation.EffectiveRotationPolicy;
import com.flipkart.grayskull.models.dto.rotation.RotationPolicyResponse;
import com.flipkart.grayskull.models.dto.rotation.UpdateRotationPolicyRequest;
import com.flipkart.grayskull.service.interfaces.RotationPolicyService;
import com.flipkart.grayskull.service.utils.RotationPolicyResolver;
import com.flipkart.grayskull.service.utils.RotationPolicyValidator;
import com.flipkart.grayskull.spi.RotationPolicySupport;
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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

import static com.flipkart.grayskull.exception.ErrorCodeException.invalidState;
import static com.flipkart.grayskull.exception.ErrorCodeException.outOfLimit;

@Service
@RequiredArgsConstructor
@Slf4j
public class RotationPolicyServiceImpl implements RotationPolicyService {

    private static final String ID_PREFIX = "pol_";

    private final RotationPolicyRepository rotationPolicyRepository;
    private final SecretRepository secretRepository;
    private final RotationPolicyMapper rotationPolicyMapper;
    private final RotationPolicyValidator validator;
    private final RotationPolicyResolver resolver;
    private final RotationPolicyAuthorizer authorizer;
    private final RotationPolicyAuditor auditor;
    private final RotationPolicySupport rotationPolicySupport;

    @Override
    @Transactional
    public RotationPolicyResponse createPolicy(CreateRotationPolicyRequest request) {
        PolicyScope scope = validator.parseScope(request.getScope());
        validator.validateKey(scope, request.getSecretType(), request.getMetadata(), request.getProject(),
                request.getSecretName());
        authorizer.check(scope, request.getProject(), RotationPolicyAuthorizer.CREATE);

        Instant now = now();
        RotationPolicy policy = RotationPolicyEntity.builder()
                .policyId(ID_PREFIX + UUID.randomUUID().toString().replace("-", ""))
                .version(1L)
                .scope(scope)
                .secretType(request.getSecretType())
                .metadata(new TreeMap<>(request.getMetadata()))
                .project(request.getProject())
                .secretName(scope == PolicyScope.SECRET ? List.copyOf(request.getSecretName()) : null)
                .state(PolicyState.ACTIVE)
                .spec(withSchedule(rotationPolicyMapper.toSpec(request.getSpec())))
                .revoke(Objects.requireNonNullElseGet(rotationPolicyMapper.toRevoke(request.getRevoke()), RevokeConfig::new))
                .notify(Objects.requireNonNullElseGet(rotationPolicyMapper.toNotify(request.getNotify()), NotifyConfig::new))
                .createdAt(now)
                .createdBy(currentUser())
                .updatedAt(now)
                .build();

        validateValues(policy, null);
        RotationPolicy saved;
        try {
            saved = rotationPolicyRepository.insert(policy);
        } catch (DuplicateKeyException e) {
            throw new AlreadyExistsException("A rotation policy already exists for this scope, secret type, metadata, "
                    + "project and secret name. A DISABLED policy must be destroyed before creating a new one.");
        }
        auditor.created(saved);
        log.info("Created rotation policy {} ({} {} {})", saved.getPolicyId(), scope, saved.getSecretType(), saved.getProject());
        return rotationPolicyMapper.toResponse(saved);
    }

    @Override
    public RotationPolicyResponse getPolicy(String policyId) {
        RotationPolicy policy = findActive(policyId);
        authorizer.check(policy.getScope(), policy.getProject(), RotationPolicyAuthorizer.READ);
        return rotationPolicyMapper.toResponse(policy);
    }

    @Override
    public List<RotationPolicyResponse> findPolicies(String scope, String secretType, Map<String, String> metadata,
                                                     String project, String secretName, String state) {
        PolicyScope scopeFilter = scope == null ? null : validator.parseScope(scope);
        PolicyState stateFilter = state == null ? PolicyState.ACTIVE : validator.parseState(state);
        List<RotationPolicy> policies = rotationPolicyRepository.find(scopeFilter, secretType, metadata, project,
                secretName, stateFilter);

        boolean superadmin = authorizer.isSuperadmin(RotationPolicyAuthorizer.READ);
        Map<String, Boolean> projectAccess = new HashMap<>();
        return policies.stream()
                .filter(policy -> superadmin || policy.getScope() == PolicyScope.GLOBAL
                        || projectAccess.computeIfAbsent(policy.getProject(), this::canReadProject))
                .map(rotationPolicyMapper::toResponse)
                .toList();
    }

    private boolean canReadProject(String project) {
        return authorizer.canAccess(PolicyScope.PROJECT, project, RotationPolicyAuthorizer.READ);
    }

    @Override
    @Transactional
    public RotationPolicyResponse updatePolicy(String policyId, UpdateRotationPolicyRequest request) {
        RotationPolicy existing = findActive(policyId);
        authorizer.check(existing.getScope(), existing.getProject(), RotationPolicyAuthorizer.UPDATE);
        if (request.getVersion() != null && !request.getVersion().equals(existing.getVersion())) {
            throw new OptimisticLockingFailureException("Rotation policy " + policyId + " is at version "
                    + existing.getVersion() + ", not " + request.getVersion());
        }

        RotationPolicy.RotationPolicyBuilder<?, ?> builder = rotationPolicyMapper.toEntity(existing).toBuilder()
                .version(existing.getVersion() + 1)
                .updatedAt(now())
                .updatedBy(currentUser());
        if (request.getSpec() != null) {
            builder.spec(withSchedule(rotationPolicyMapper.toSpec(request.getSpec())));
        }
        if (request.getRevoke() != null) {
            builder.revoke(rotationPolicyMapper.toRevoke(request.getRevoke()));
        }
        if (request.getNotify() != null) {
            builder.notify(rotationPolicyMapper.toNotify(request.getNotify()));
        }
        RotationPolicy updated = builder.build();

        validateValues(updated, existing);
        RotationPolicy saved = rotationPolicyRepository.replace(updated, existing.getVersion());
        auditor.updated(existing, saved);
        return withAffectedSecrets(saved);
    }

    @Override
    @Transactional
    public RotationPolicyResponse disablePolicy(String policyId) {
        RotationPolicy existing = rotationPolicyRepository.findById(policyId).orElseThrow(() -> notFound(policyId));
        authorizer.check(existing.getScope(), existing.getProject(), RotationPolicyAuthorizer.DELETE);
        if (existing.getScope() == PolicyScope.GLOBAL) {
            throw invalidState("GLOBAL rotation policies cannot be deleted");
        }
        if (existing.getState() == PolicyState.DISABLED) {
            throw invalidState("Rotation policy " + policyId + " is already DISABLED");
        }
        Instant now = now();
        String user = currentUser();
        RotationPolicy disabled = rotationPolicyMapper.toEntity(existing).toBuilder()
                .state(PolicyState.DISABLED)
                .version(existing.getVersion() + 1)
                .deletedAt(now)
                .deletedBy(user)
                .updatedAt(now)
                .updatedBy(user)
                .build();
        RotationPolicy saved = rotationPolicyRepository.replace(disabled, existing.getVersion());
        auditor.disabled(existing, saved);
        log.info("Disabled rotation policy {}", policyId);
        return withAffectedSecrets(saved);
    }

    @Override
    @Transactional
    public DestroyRotationPolicyResponse destroyPolicy(String policyId) {
        RotationPolicy existing = rotationPolicyRepository.findById(policyId).orElseThrow(() -> notFound(policyId));
        authorizer.check(existing.getScope(), existing.getProject(), RotationPolicyAuthorizer.DELETE);
        if (existing.getState() != PolicyState.DISABLED) {
            throw invalidState("Only DISABLED rotation policies can be destroyed; soft-delete " + policyId + " first");
        }
        rotationPolicyRepository.deleteDisabled(policyId, existing.getVersion());
        auditor.destroyed(existing);
        log.info("Destroyed rotation policy {}", policyId);
        return new DestroyRotationPolicyResponse(policyId, true);
    }

    @Override
    public Optional<EffectiveRotationPolicy> resolveForSecret(Secret secret) {
        return rotationPolicySupport.secretTypeOf(secret).map(secretType -> resolver.resolve(
                rotationPolicyRepository.findActiveCandidates(secretType, secret.getProjectId()),
                secretType, secret.getProjectId(), secret.getName(), rotationPolicySupport.metadataOf(secret)));
    }

    @Override
    @Transactional
    public boolean seedGlobalPolicy(RotationPolicy policy) {
        boolean exists = rotationPolicyRepository.find(PolicyScope.GLOBAL, policy.getSecretType(), policy.getMetadata(),
                        null, null, null).stream()
                .anyMatch(stored -> Objects.equals(stored.getMetadata(), policy.getMetadata()));
        if (exists) {
            return false;
        }
        Instant now = now();
        RotationPolicy seed = rotationPolicyMapper.mapToEntity(policy).toBuilder()
                .scope(PolicyScope.GLOBAL)
                .version(1L)
                .state(PolicyState.ACTIVE)
                .metadata(new TreeMap<>(policy.getMetadata()))
                .project(null)
                .secretName(null)
                .createdAt(now)
                .createdBy(AuditConstants.DEFAULT_USER)
                .updatedAt(now)
                .build();
        RotationPolicy saved = rotationPolicyRepository.insert(seed);
        auditor.created(saved);
        return true;
    }

    /**
     * Checks the values of a new or changed policy: their ranges, how they relate once inherited values are filled in,
     * and that max_lifetime_days is not raised above the GLOBAL value unless the caller is a superadmin.
     */
    private void validateValues(RotationPolicy policy, RotationPolicy previous) {
        EffectiveRotationPolicy own = resolver.merge(List.of(policy));
        validator.validateFieldValues(policy, own);

        List<RotationPolicy> candidates = rotationPolicyRepository.findActiveCandidates(policy.getSecretType(),
                policy.getProject());
        List<RotationPolicy> chain = new ArrayList<>();
        chain.add(policy);
        chain.addAll(resolver.parentChain(candidates, policy));
        validator.validateEffective(resolver.merge(chain));

        if (policy.getScope() == PolicyScope.GLOBAL || own.maxLifetimeDays() == null) {
            return;
        }
        Integer previousMax = previous == null ? null : resolver.merge(List.of(previous)).maxLifetimeDays();
        Integer globalMax = resolver.globalFor(candidates, policy.getSecretType(), policy.getMetadata())
                .map(global -> resolver.merge(List.of(global)).maxLifetimeDays())
                .orElse(null);
        boolean raised = previousMax == null || own.maxLifetimeDays() > previousMax;
        if (globalMax != null && own.maxLifetimeDays() > globalMax && raised
                && !authorizer.isSuperadmin(previous == null ? RotationPolicyAuthorizer.CREATE : RotationPolicyAuthorizer.UPDATE)) {
            throw outOfLimit("max_lifetime_days " + own.maxLifetimeDays() + " is above the GLOBAL value " + globalMax
                    + "; this needs an AppSec exception (superadmin)");
        }
    }

    /**
     * Adds the secrets whose effective policy this PROJECT or SECRET policy touches, with their hard expiry under the
     * policies as they are now stored. Not computed for GLOBAL policies, which can cover very many secrets.
     */
    private RotationPolicyResponse withAffectedSecrets(RotationPolicy policy) {
        RotationPolicyResponse response = rotationPolicyMapper.toResponse(policy);
        if (policy.getScope() == PolicyScope.GLOBAL) {
            return response;
        }
        String project = policy.getProject();
        List<Secret> secrets;
        if (policy.getScope() == PolicyScope.SECRET) {
            secrets = policy.getSecretName().stream()
                    .map(name -> secretRepository.findByProjectIdAndNameAndState(project, name, LifecycleState.ACTIVE))
                    .flatMap(Optional::stream)
                    .toList();
        } else {
            int count = (int) secretRepository.countByProjectIdAndState(project, LifecycleState.ACTIVE);
            secrets = count == 0 ? List.of() : secretRepository.findByProjectIdAndState(project, LifecycleState.ACTIVE, 0, count);
        }

        List<RotationPolicy> candidates = rotationPolicyRepository.findActiveCandidates(policy.getSecretType(), project);
        List<AffectedSecret> affected = secrets.stream()
                .filter(secret -> rotationPolicySupport.secretTypeOf(secret).filter(policy.getSecretType()::equals).isPresent())
                .filter(secret -> RotationPolicyResolver.metadataMatches(policy.getMetadata(), rotationPolicySupport.metadataOf(secret)))
                .map(secret -> {
                    EffectiveRotationPolicy effective = resolver.resolve(candidates, policy.getSecretType(), project,
                            secret.getName(), rotationPolicySupport.metadataOf(secret));
                    return new AffectedSecret(secret.getName(), hardExpiry(secret, effective));
                })
                .toList();
        return response.toBuilder().affectedSecrets(affected).build();
    }

    /**
     * Activation of the current version plus max_lifetime_days.
     */
    private static Instant hardExpiry(Secret secret, EffectiveRotationPolicy effective) {
        Instant activation = secret.getLastRotated() != null ? secret.getLastRotated() : secret.getCreationTime();
        if (activation == null || effective.maxLifetimeDays() == null) {
            return null;
        }
        return activation.plus(Duration.ofDays(effective.maxLifetimeDays()));
    }

    private RotationPolicy findActive(String policyId) {
        return rotationPolicyRepository.findById(policyId)
                .filter(policy -> policy.getState() == PolicyState.ACTIVE)
                .orElseThrow(() -> notFound(policyId));
    }

    private static PolicySpec withSchedule(PolicySpec spec) {
        if (spec == null) {
            return new PolicySpec(new Schedule());
        }
        if (spec.getSchedule() == null) {
            spec.setSchedule(new Schedule());
        }
        return spec;
    }

    private static NotFoundException notFound(String policyId) {
        return new NotFoundException("Rotation policy not found: " + policyId);
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }

    private static String currentUser() {
        return Optional.ofNullable(SecurityContextHolder.getContext().getAuthentication())
                .map(Authentication::getName)
                .orElse(AuditConstants.DEFAULT_USER);
    }
}
