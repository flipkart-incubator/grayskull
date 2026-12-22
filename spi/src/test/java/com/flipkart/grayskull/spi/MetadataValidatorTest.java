package com.flipkart.grayskull.spi;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DisplayName("MetadataValidator Unit Tests")
class MetadataValidatorTest {

    @Test
    @DisplayName("validateMetadata receives the provider and the merged map")
    void validateMetadata_receivesProviderAndMergedMap() {
        List<Object[]> calls = new ArrayList<>();
        MetadataValidator validator = (provider, metadata) -> calls.add(new Object[]{provider, metadata});
        Map<String, Object> merged = Map.of("rotateUrl", "https://example.com/rotate");

        validator.validateMetadata("external-provider", merged);

        assertEquals(1, calls.size());
        assertEquals("external-provider", calls.get(0)[0]);
        assertEquals(merged, calls.get(0)[1]);
    }

    @Test
    @DisplayName("validateMetadataUpdate does nothing by default")
    void validateMetadataUpdate_defaultIsNoOp() {
        MetadataValidator validator = (provider, metadata) -> { };

        validator.validateMetadataUpdate(null, Map.of("k", "v"), () -> { throw new AssertionError("must stay lazy"); });
    }
}
