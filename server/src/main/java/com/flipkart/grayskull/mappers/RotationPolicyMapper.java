package com.flipkart.grayskull.mappers;

import com.flipkart.grayskull.entities.RotationPolicyEntity;
import com.flipkart.grayskull.models.dto.rotation.NotifyConfigDto;
import com.flipkart.grayskull.models.dto.rotation.PolicySpecDto;
import com.flipkart.grayskull.models.dto.rotation.RevokeConfigDto;
import com.flipkart.grayskull.models.dto.rotation.RotationPolicyResponse;
import com.flipkart.grayskull.spi.models.rotation.NotifyConfig;
import com.flipkart.grayskull.spi.models.rotation.PolicySpec;
import com.flipkart.grayskull.spi.models.rotation.RevokeConfig;
import com.flipkart.grayskull.spi.models.rotation.RotationPolicy;
import org.mapstruct.AnnotateWith;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;

@Mapper(componentModel = MappingConstants.ComponentModel.SPRING)
@AnnotateWith(GeneratedMapper.class)
public interface RotationPolicyMapper {

    /**
     * Always creates a new entity object, even if the argument already is one.
     */
    RotationPolicyEntity mapToEntity(RotationPolicy policy);

    default RotationPolicyEntity toEntity(RotationPolicy policy) {
        if (policy instanceof RotationPolicyEntity entity) {
            return entity;
        }
        return mapToEntity(policy);
    }

    @Mapping(target = "affectedSecrets", ignore = true)
    @Mapping(target = "affectedSecretsTruncated", ignore = true)
    RotationPolicyResponse toResponse(RotationPolicy policy);

    PolicySpec toSpec(PolicySpecDto dto);

    RevokeConfig toRevoke(RevokeConfigDto dto);

    NotifyConfig toNotify(NotifyConfigDto dto);
}
