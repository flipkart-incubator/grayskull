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
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

import static com.flipkart.grayskull.models.dto.rotation.EffectiveRotationPolicy.*;

/**
 * Works out which policies apply to a secret and merges them: SECRET over PROJECT over GLOBAL, field by field.
 * <p>
 * A policy matches a secret when its secret type is the secret's type and every entry of its metadata is in the
 * secret's metadata. When several policies of one scope match, the one with the most metadata entries wins, and ties
 * go to the smallest policy id so the result is stable. When no GLOBAL policy is stored, the matching entry of
 * {@link RotationPolicySupport#globalDefaults()} is used.
 */
@Component
@RequiredArgsConstructor
public class RotationPolicyResolver {

    private final RotationPolicySupport rotationPolicySupport;

    /**
     * Resolves the policy values for one secret.
     *
     * @param candidates ACTIVE policies that may apply, e.g. from
     *                   {@link com.flipkart.grayskull.spi.repositories.RotationPolicyRepository#findActiveCandidates}
     */
    public EffectiveRotationPolicy resolve(Collection<? extends RotationPolicy> candidates, String secretType,
                                           String project, String secretName, Map<String, String> secretMetadata) {
        return merge(chain(candidates, secretType, project, secretName, secretMetadata));
    }

    /**
     * The policies that apply to one secret, nearest first: the best SECRET, PROJECT and GLOBAL match, where present.
     */
    public List<RotationPolicy> chain(Collection<? extends RotationPolicy> candidates, String secretType,
                                      String project, String secretName, Map<String, String> secretMetadata) {
        List<RotationPolicy> chain = new ArrayList<>();
        bestMatch(candidates, PolicyScope.SECRET, secretType, project, secretName, secretMetadata).ifPresent(chain::add);
        bestMatch(candidates, PolicyScope.PROJECT, secretType, project, null, secretMetadata).ifPresent(chain::add);
        globalFor(candidates, secretType, secretMetadata).ifPresent(chain::add);
        return chain;
    }

    /**
     * Every GLOBAL policy that can apply to some secret the given metadata also matches: those whose metadata does not
     * contradict it (a narrower GLOBAL such as {environment: PROD, tier: critical} counts for {environment: PROD}).
     * Built-in defaults are included unless a stored GLOBAL has the same metadata.
     */
    public List<RotationPolicy> globalsOverlapping(Collection<? extends RotationPolicy> candidates, String secretType,
                                                   Map<String, String> metadata) {
        List<RotationPolicy> stored = candidates.stream()
                .filter(p -> p.getScope() == PolicyScope.GLOBAL && Objects.equals(p.getSecretType(), secretType))
                .filter(p -> p.getState() == null || p.getState() == PolicyState.ACTIVE)
                .filter(p -> metadataOverlaps(p.getMetadata(), metadata))
                .map(RotationPolicy.class::cast)
                .toList();
        List<RotationPolicy> result = new ArrayList<>(stored);
        rotationPolicySupport.globalDefaults().stream()
                .filter(p -> Objects.equals(p.getSecretType(), secretType))
                .filter(p -> metadataOverlaps(p.getMetadata(), metadata))
                .filter(p -> stored.stream().noneMatch(s -> Objects.equals(s.getMetadata(), p.getMetadata())))
                .forEach(result::add);
        return result;
    }

    /**
     * The policies in the layers above the given policy, nearest first. For a SECRET policy that is the matching
     * PROJECT policy and then the GLOBAL one; for a PROJECT policy only the GLOBAL one; for GLOBAL nothing.
     */
    public List<RotationPolicy> parentChain(Collection<? extends RotationPolicy> candidates, RotationPolicy policy) {
        List<RotationPolicy> chain = new ArrayList<>();
        if (policy.getScope() == PolicyScope.GLOBAL) {
            return chain;
        }
        if (policy.getScope() == PolicyScope.SECRET) {
            bestMatch(candidates, PolicyScope.PROJECT, policy.getSecretType(), policy.getProject(), null,
                    policy.getMetadata()).ifPresent(chain::add);
        }
        globalFor(candidates, policy.getSecretType(), policy.getMetadata()).ifPresent(chain::add);
        return chain;
    }

    /**
     * The GLOBAL policy for a secret type and metadata: a stored one if any matches, otherwise a built-in default.
     */
    public Optional<RotationPolicy> globalFor(Collection<? extends RotationPolicy> candidates, String secretType,
                                              Map<String, String> metadata) {
        return bestMatch(candidates, PolicyScope.GLOBAL, secretType, null, null, metadata)
                .or(() -> bestMatch(rotationPolicySupport.globalDefaults(), PolicyScope.GLOBAL, secretType, null, null, metadata));
    }

    /**
     * Merges policies field by field; for every field the first policy in the list that sets it wins.
     */
    public EffectiveRotationPolicy merge(List<? extends RotationPolicy> chainNearestFirst) {
        Map<String, String> sources = new LinkedHashMap<>();
        return new EffectiveRotationPolicy(
                pick(chainNearestFirst, MAX_LIFETIME_DAYS, sources, p -> schedule(p).getMaxLifetimeDays()),
                pick(chainNearestFirst, ROTATE_BEFORE_DAYS, sources, p -> schedule(p).getRotateBeforeDays()),
                pick(chainNearestFirst, REVOKE_ENABLED, sources, p -> revoke(p).getEnabled()),
                pick(chainNearestFirst, GRACE_DAYS, sources, p -> revoke(p).getGraceDays()),
                pick(chainNearestFirst, PRE_NOTIFY_DAYS, sources, p -> notify(p).getPreNotifyDays()),
                pick(chainNearestFirst, UPLOAD_REMINDER, sources, p -> notify(p).getUploadReminder()),
                sources);
    }

    /**
     * Whether every entry of the policy metadata is present, with the same value, in the secret metadata.
     */
    public static boolean metadataMatches(Map<String, String> policyMetadata, Map<String, String> secretMetadata) {
        if (policyMetadata == null || policyMetadata.isEmpty()) {
            return true;
        }
        if (secretMetadata == null) {
            return false;
        }
        return policyMetadata.entrySet().stream()
                .allMatch(entry -> Objects.equals(entry.getValue(), secretMetadata.get(entry.getKey())));
    }

    /**
     * Whether two metadata maps can both match one secret: every key they share has the same value.
     */
    public static boolean metadataOverlaps(Map<String, String> a, Map<String, String> b) {
        if (a == null || b == null) {
            return true;
        }
        return a.entrySet().stream()
                .allMatch(entry -> !b.containsKey(entry.getKey()) || Objects.equals(entry.getValue(), b.get(entry.getKey())));
    }

    private Optional<RotationPolicy> bestMatch(Collection<? extends RotationPolicy> candidates, PolicyScope scope,
                                               String secretType, String project, String secretName,
                                               Map<String, String> metadata) {
        return candidates.stream()
                .filter(p -> p.getScope() == scope)
                .filter(p -> p.getState() == null || p.getState() == PolicyState.ACTIVE)
                .filter(p -> Objects.equals(p.getSecretType(), secretType))
                .filter(p -> scope == PolicyScope.GLOBAL || Objects.equals(p.getProject(), project))
                .filter(p -> scope != PolicyScope.SECRET
                        || (secretName != null && p.getSecretName() != null && p.getSecretName().contains(secretName)))
                .filter(p -> metadataMatches(p.getMetadata(), metadata))
                .map(RotationPolicy.class::cast)
                .min(Comparator.<RotationPolicy>comparingInt(p -> p.getMetadata() == null ? 0 : -p.getMetadata().size())
                        .thenComparing(p -> Objects.toString(p.getPolicyId(), "")));
    }

    private static <T> T pick(List<? extends RotationPolicy> chain, String field, Map<String, String> sources,
                              Function<RotationPolicy, T> getter) {
        for (RotationPolicy policy : chain) {
            T value = getter.apply(policy);
            if (value != null) {
                sources.put(field, policy.getPolicyId());
                return value;
            }
        }
        return null;
    }

    private static Schedule schedule(RotationPolicy policy) {
        PolicySpec spec = policy.getSpec();
        return spec == null || spec.getSchedule() == null ? new Schedule() : spec.getSchedule();
    }

    private static RevokeConfig revoke(RotationPolicy policy) {
        return policy.getRevoke() == null ? new RevokeConfig() : policy.getRevoke();
    }

    private static NotifyConfig notify(RotationPolicy policy) {
        return policy.getNotify() == null ? new NotifyConfig() : policy.getNotify();
    }
}
