package com.flipkart.grayskull.service.utils;

import com.flipkart.grayskull.models.dto.rotation.EffectiveRotationPolicy;
import com.flipkart.grayskull.spi.models.enums.PolicyScope;
import com.flipkart.grayskull.spi.models.enums.PolicyState;
import com.flipkart.grayskull.spi.models.rotation.NotifyConfig;
import com.flipkart.grayskull.spi.models.rotation.PolicySpec;
import com.flipkart.grayskull.spi.models.rotation.RevokeConfig;
import com.flipkart.grayskull.spi.models.rotation.RotationPolicy;
import com.flipkart.grayskull.spi.models.rotation.Schedule;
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

/** Finds the policies that apply to a secret and merges them field by field: SECRET over PROJECT over GLOBAL. */
@Component
public class RotationPolicyResolver {

    public EffectiveRotationPolicy resolve(Collection<RotationPolicy> candidates, String secretType,
                                           String project, String secretName, Map<String, String> secretMetadata) {
        return merge(chain(candidates, secretType, project, secretName, secretMetadata));
    }

    /** Best SECRET, PROJECT and GLOBAL match for a secret, nearest first. */
    public List<RotationPolicy> chain(Collection<RotationPolicy> candidates, String secretType,
                                      String project, String secretName, Map<String, String> secretMetadata) {
        List<RotationPolicy> chain = new ArrayList<>();
        bestMatch(candidates, PolicyScope.SECRET, secretType, project, secretName, secretMetadata).ifPresent(chain::add);
        bestMatch(candidates, PolicyScope.PROJECT, secretType, project, null, secretMetadata).ifPresent(chain::add);
        globalFor(candidates, secretType, secretMetadata).ifPresent(chain::add);
        return chain;
    }

    /** GLOBAL policies whose metadata does not conflict with the given metadata. */
    public List<RotationPolicy> globalsOverlapping(Collection<RotationPolicy> candidates, String secretType,
                                                   Map<String, String> metadata) {
        return candidates.stream()
                .filter(p -> p.getScope() == PolicyScope.GLOBAL && Objects.equals(p.getSecretType(), secretType))
                .filter(p -> p.getState() != PolicyState.DISABLED)
                .filter(p -> metadataOverlaps(p.getMetadata(), metadata))
                .toList();
    }

    /** Policies above the given one, nearest first. */
    public List<RotationPolicy> parentChain(Collection<RotationPolicy> candidates, RotationPolicy policy) {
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

    public Optional<RotationPolicy> globalFor(Collection<RotationPolicy> candidates, String secretType,
                                              Map<String, String> metadata) {
        return bestMatch(candidates, PolicyScope.GLOBAL, secretType, null, null, metadata);
    }

    /** Merges field by field; the first policy that sets a field wins. */
    public EffectiveRotationPolicy merge(List<RotationPolicy> chainNearestFirst) {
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

    /** True if every policy metadata entry is in the secret metadata. */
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

    /** True if the two maps agree on every key they share. */
    public static boolean metadataOverlaps(Map<String, String> a, Map<String, String> b) {
        if (a == null || b == null) {
            return true;
        }
        return a.entrySet().stream()
                .allMatch(entry -> !b.containsKey(entry.getKey()) || Objects.equals(entry.getValue(), b.get(entry.getKey())));
    }

    private Optional<RotationPolicy> bestMatch(Collection<RotationPolicy> candidates, PolicyScope scope,
                                               String secretType, String project, String secretName,
                                               Map<String, String> metadata) {
        return candidates.stream()
                .filter(p -> p.getScope() == scope)
                .filter(p -> p.getState() != PolicyState.DISABLED)
                .filter(p -> Objects.equals(p.getSecretType(), secretType))
                .filter(p -> scope == PolicyScope.GLOBAL || Objects.equals(p.getProject(), project))
                .filter(p -> scope != PolicyScope.SECRET
                        || (secretName != null && p.getSecretName() != null && p.getSecretName().contains(secretName)))
                .filter(p -> metadataMatches(p.getMetadata(), metadata))
                .min(Comparator.<RotationPolicy>comparingInt(p -> -p.getMetadata().size())
                        .thenComparing(RotationPolicy::getPolicyId));
    }

    private static <T> T pick(List<RotationPolicy> chain, String field, Map<String, String> sources,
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
