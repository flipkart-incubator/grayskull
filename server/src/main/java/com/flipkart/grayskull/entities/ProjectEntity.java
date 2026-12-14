package com.flipkart.grayskull.entities;

import com.flipkart.grayskull.spi.models.Project;
import com.flipkart.grayskull.valuereuse.HmacKey;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.springframework.data.annotation.Id;
import java.util.List;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * MongoDB entity implementation for Project.
 * Extends the SPI contract with Spring Data annotations.
 */
@SuperBuilder(toBuilder = true)
@Getter
@NoArgsConstructor
@Document(collection = "project")
public class ProjectEntity extends Project {

    /**
     * HMAC key versions used for the secret value reuse check. Written only through atomic updates in
     * {@code HmacKeyService}, never by saving this entity back, so a concurrent save cannot drop a key.
     */
    private List<HmacKey> hmacKeys;

    @Id
    @Override
    public String getId() {
        return super.getId();
    }
}
