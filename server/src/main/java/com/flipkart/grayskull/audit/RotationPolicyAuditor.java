package com.flipkart.grayskull.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import com.flipkart.grayskull.audit.utils.RequestUtils;
import com.flipkart.grayskull.configuration.properties.RotationPolicyProperties;
import com.flipkart.grayskull.mappers.RotationPolicyMapper;
import com.flipkart.grayskull.spi.authn.GrayskullAuthentication;
import com.flipkart.grayskull.spi.models.AuditEntry;
import com.flipkart.grayskull.spi.models.rotation.RotationPolicy;
import com.flipkart.grayskull.spi.repositories.AuditEntryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import static com.flipkart.grayskull.audit.AuditConstants.*;

/**
 * Writes audit entries for rotation policy changes. It is called inside the same transaction as the change, so a
 * change is never stored without its audit entry.
 * <p>
 * Metadata holds JSON under {@code old} and {@code new}. Create stores the whole new policy; update stores only the
 * changed fields as dotted paths plus the version; soft delete stores the state change; hard delete stores the id,
 * version and state of the removed policy.
 */
@Component
@RequiredArgsConstructor
public class RotationPolicyAuditor {

    private static final Set<String> IGNORED_IN_DIFF = Set.of("version", "updated_at", "updated_by", "affected_secrets");

    private final AuditEntryRepository auditEntryRepository;
    private final RequestUtils requestUtils;
    private final RotationPolicyMapper rotationPolicyMapper;
    private final RotationPolicyProperties properties;
    private final ObjectMapper objectMapper;

    public void created(RotationPolicy policy) {
        Map<String, Object> newValues = objectMapper.convertValue(rotationPolicyMapper.toResponse(policy),
                objectMapper.getTypeFactory().constructMapType(LinkedHashMap.class, String.class, Object.class));
        newValues.remove("affected_secrets");
        save(policy, AuditAction.CREATE_ROTATION_POLICY, null, newValues);
    }

    public void updated(RotationPolicy before, RotationPolicy after) {
        Map<String, JsonNode> oldFlat = flatten(before);
        Map<String, JsonNode> newFlat = flatten(after);
        Map<String, Object> oldValues = new LinkedHashMap<>();
        Map<String, Object> newValues = new LinkedHashMap<>();
        Set<String> keys = new TreeSet<>(oldFlat.keySet());
        keys.addAll(newFlat.keySet());
        for (String key : keys) {
            JsonNode oldValue = oldFlat.getOrDefault(key, NullNode.getInstance());
            JsonNode newValue = newFlat.getOrDefault(key, NullNode.getInstance());
            if (!IGNORED_IN_DIFF.contains(key) && !oldValue.equals(newValue)) {
                oldValues.put(key, oldValue);
                newValues.put(key, newValue);
            }
        }
        oldValues.put("version", before.getVersion());
        newValues.put("version", after.getVersion());
        save(after, AuditAction.UPDATE_ROTATION_POLICY, oldValues, newValues);
    }

    public void disabled(RotationPolicy before, RotationPolicy after) {
        Map<String, Object> oldValues = new LinkedHashMap<>();
        oldValues.put("state", before.getState());
        oldValues.put("version", before.getVersion());
        Map<String, Object> newValues = new LinkedHashMap<>();
        newValues.put("state", after.getState());
        newValues.put("version", after.getVersion());
        newValues.put("deleted_at", after.getDeletedAt());
        newValues.put("deleted_by", after.getDeletedBy());
        save(after, AuditAction.DELETE_ROTATION_POLICY, oldValues, newValues);
    }

    public void destroyed(RotationPolicy policy) {
        Map<String, Object> oldValues = new LinkedHashMap<>();
        oldValues.put("policy_id", policy.getPolicyId());
        oldValues.put("version", policy.getVersion());
        oldValues.put("state", policy.getState());
        save(policy, AuditAction.DESTROY_ROTATION_POLICY, oldValues, null);
    }

    private void save(RotationPolicy policy, AuditAction action, Map<String, Object> oldValues,
                      Map<String, Object> newValues) {
        Map<String, String> metadata = new HashMap<>();
        Map<String, String> ips = null;
        if (RequestContextHolder.getRequestAttributes() != null) {
            metadata.putAll(requestUtils.getAdditionalMetadata());
            ips = requestUtils.getRemoteIPs();
        }
        try {
            if (oldValues != null) {
                metadata.put(OLD_METADATA_KEY, objectMapper.writeValueAsString(oldValues));
            }
            if (newValues != null) {
                metadata.put(NEW_METADATA_KEY, objectMapper.writeValueAsString(newValues));
            }
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Failed to serialize audit metadata", e);
        }
        AuditEntry entry = AuditEntry.builder()
                .projectId(policy.getProject() != null ? policy.getProject() : properties.getGlobalProjectId())
                .resourceType(RESOURCE_TYPE_ROTATION_POLICY)
                .resourceName(policy.getPolicyId())
                .resourceVersion(policy.getVersion() == null ? null : policy.getVersion().intValue())
                .action(action.name())
                .userId(currentUser())
                .actorId(currentActor())
                .ips(ips)
                .metadata(metadata)
                .build();
        auditEntryRepository.save(entry);
    }

    private Map<String, JsonNode> flatten(RotationPolicy policy) {
        Map<String, JsonNode> flat = new LinkedHashMap<>();
        flatten("", objectMapper.valueToTree(rotationPolicyMapper.toResponse(policy)), flat);
        return flat;
    }

    private static void flatten(String prefix, JsonNode node, Map<String, JsonNode> flat) {
        if (node.isObject() && !node.isEmpty()) {
            node.fields().forEachRemaining(field -> flatten(prefix + field.getKey() + ".", field.getValue(), flat));
        } else {
            flat.put(prefix.substring(0, prefix.length() - 1), node);
        }
    }

    private static String currentUser() {
        return Optional.ofNullable(SecurityContextHolder.getContext().getAuthentication())
                .map(Authentication::getName)
                .orElse(DEFAULT_USER);
    }

    private static String currentActor() {
        return Optional.ofNullable(SecurityContextHolder.getContext().getAuthentication())
                .filter(GrayskullAuthentication.class::isInstance)
                .map(GrayskullAuthentication.class::cast)
                .map(GrayskullAuthentication::getActor)
                .orElse(null);
    }
}
