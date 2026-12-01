package com.flipkart.grayskull.spimpl.repositories;

import com.flipkart.grayskull.entities.RotationPolicyEntity;
import com.flipkart.grayskull.mappers.RotationPolicyMapper;
import com.flipkart.grayskull.spi.models.enums.PolicyScope;
import com.flipkart.grayskull.spi.models.enums.PolicyState;
import com.flipkart.grayskull.spi.models.rotation.RotationPolicy;
import com.flipkart.grayskull.spi.repositories.RotationPolicyRepository;
import lombok.AllArgsConstructor;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import static org.springframework.data.mongodb.core.query.Criteria.where;

@Repository
@AllArgsConstructor
public class RotationPolicyRepositoryImpl implements RotationPolicyRepository {

    private static final String ID = "_id";
    private static final String VERSION = "version";

    private final MongoTemplate mongoTemplate;
    private final RotationPolicyMapper mapper;

    @Override
    public RotationPolicy insert(RotationPolicy policy) {
        return mongoTemplate.insert(toSortedEntity(policy));
    }

    @Override
    public Optional<RotationPolicy> findById(String policyId) {
        return Optional.ofNullable(mongoTemplate.findById(policyId, RotationPolicyEntity.class));
    }

    @Override
    public List<RotationPolicy> find(PolicyScope scope, String secretType, Map<String, String> metadata, String project,
                                     String secretName, PolicyState state) {
        Query query = filterQuery(scope, secretType, metadata, project, secretName, state).with(Sort.by(ID));
        return List.copyOf(mongoTemplate.find(query, RotationPolicyEntity.class));
    }

    @Override
    public List<RotationPolicy> find(PolicyScope scope, String secretType, Map<String, String> metadata, String project,
                                     String secretName, PolicyState state, int offset, int limit) {
        Query query = filterQuery(scope, secretType, metadata, project, secretName, state)
                .with(Sort.by(ID)).skip(offset).limit(limit);
        return List.copyOf(mongoTemplate.find(query, RotationPolicyEntity.class));
    }

    @Override
    public long count(PolicyScope scope, String secretType, Map<String, String> metadata, String project,
                      String secretName, PolicyState state) {
        return mongoTemplate.count(filterQuery(scope, secretType, metadata, project, secretName, state),
                RotationPolicyEntity.class);
    }

    private static Query filterQuery(PolicyScope scope, String secretType, Map<String, String> metadata, String project,
                                     String secretName, PolicyState state) {
        List<Criteria> criteria = new ArrayList<>();
        addIfNotNull(criteria, "scope", scope);
        addIfNotNull(criteria, "secretType", secretType);
        if (project != null) {
            // GLOBAL policies apply to every project, so a project filter also returns them
            criteria.add(new Criteria().orOperator(where("project").is(project), where("scope").is(PolicyScope.GLOBAL)));
        }
        addIfNotNull(criteria, "secretName", secretName);
        addIfNotNull(criteria, "state", state);
        if (metadata != null) {
            metadata.forEach((key, value) -> criteria.add(where("metadata." + key).is(value)));
        }
        return criteria.isEmpty() ? new Query() : new Query(new Criteria().andOperator(criteria));
    }

    @Override
    public List<RotationPolicy> findActiveCandidates(String secretType, String project) {
        Criteria scopeOrProject = new Criteria().orOperator(
                where("scope").is(PolicyScope.GLOBAL),
                where("project").is(project));
        Query query = new Query(new Criteria().andOperator(
                where("secretType").is(secretType),
                where("state").is(PolicyState.ACTIVE),
                scopeOrProject));
        return List.copyOf(mongoTemplate.find(query, RotationPolicyEntity.class));
    }

    @Override
    public RotationPolicy replace(RotationPolicy policy, long expectedVersion) {
        Query query = new Query(where(ID).is(policy.getPolicyId()).and(VERSION).is(expectedVersion));
        RotationPolicyEntity entity = toSortedEntity(policy);
        if (mongoTemplate.findAndReplace(query, entity) == null) {
            throw new OptimisticLockingFailureException("Rotation policy " + policy.getPolicyId()
                    + " was modified or removed by another request");
        }
        return entity;
    }

    @Override
    public void deleteDisabled(String policyId, long expectedVersion) {
        Query query = new Query(where(ID).is(policyId).and(VERSION).is(expectedVersion)
                .and("state").is(PolicyState.DISABLED));
        if (mongoTemplate.remove(query, RotationPolicyEntity.class).getDeletedCount() == 0) {
            throw new OptimisticLockingFailureException("Rotation policy " + policyId
                    + " was modified or removed by another request");
        }
    }

    private RotationPolicyEntity toSortedEntity(RotationPolicy policy) {
        RotationPolicyEntity entity = mapper.mapToEntity(policy);
        if (entity.getMetadata() != null) {
            entity.setMetadata(new TreeMap<>(entity.getMetadata()));
        }
        return entity;
    }

    private static void addIfNotNull(List<Criteria> criteria, String field, Object value) {
        if (value != null) {
            criteria.add(where(field).is(value));
        }
    }
}
