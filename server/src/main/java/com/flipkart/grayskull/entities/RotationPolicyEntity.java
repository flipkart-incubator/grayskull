package com.flipkart.grayskull.entities;

import com.flipkart.grayskull.spi.models.rotation.RotationPolicy;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * MongoDB entity for {@link RotationPolicy}.
 * <p>
 * The unique index allows one policy, in any state, per (scope, secretType, metadata, project, secretName). Metadata
 * is stored with sorted keys so that the index does not depend on key order. secretName is an array, so for SECRET
 * policies the index also stops two policies from naming the same secret.
 * <p>
 * {@code version} is managed by the repository (version-guarded replace) and not by Spring Data's {@code @Version},
 * because it must start at 1 and also go up on soft delete.
 * <p>
 * It has no builder of its own: policies are built with {@link RotationPolicy#builder()} and mapped to this entity by
 * {@link com.flipkart.grayskull.mappers.RotationPolicyMapper}.
 */
@NoArgsConstructor
@Getter
@Document(collection = "rotation_policy")
@CompoundIndex(name = "scope_type_metadata_project_secret_idx",
        def = "{'scope': 1, 'secretType': 1, 'metadata': 1, 'project': 1, 'secretName': 1}", unique = true)
@CompoundIndex(name = "type_state_project_idx", def = "{'secretType': 1, 'state': 1, 'project': 1}")
public class RotationPolicyEntity extends RotationPolicy {

    @Id
    @Override
    public String getPolicyId() {
        return super.getPolicyId();
    }
}
