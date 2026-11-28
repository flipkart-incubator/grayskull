package com.flipkart.grayskull.spimpl.rotation;

import com.flipkart.grayskull.spi.models.Secret;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class DefaultRotationPolicySupportTest {

    private final DefaultRotationPolicySupport support = new DefaultRotationPolicySupport();

    @Test
    void validateKey_needsTypeAndMetadata() {
        assertDoesNotThrow(() -> support.validateKey("ANY", Map.of("environment", "PROD")));
        assertThrows(IllegalArgumentException.class, () -> support.validateKey(null, Map.of("a", "b")));
        assertThrows(IllegalArgumentException.class, () -> support.validateKey(" ", Map.of("a", "b")));
        assertThrows(IllegalArgumentException.class, () -> support.validateKey("ANY", null));
        assertThrows(IllegalArgumentException.class, () -> support.validateKey("ANY", Map.of()));
    }

    @Test
    void globalDefaults_isEmpty() {
        assertEquals(List.of(), support.globalDefaults());
    }

    @Test
    void secretTypeOf_readsStringTypeFromProviderMeta() {
        assertEquals(Optional.of("API_KEY"), support.secretTypeOf(secret(Map.of("type", "API_KEY"))));
        assertEquals(Optional.empty(), support.secretTypeOf(secret(Map.of("type", 5))));
        assertEquals(Optional.empty(), support.secretTypeOf(secret(Map.of())));
        assertEquals(Optional.empty(), support.secretTypeOf(secret(null)));
    }

    @Test
    void metadataOf_keepsScalarValuesAsStrings() {
        Map<String, Object> meta = new HashMap<>();
        meta.put("environment", "PROD");
        meta.put("days", 30);
        meta.put("critical", true);
        meta.put("tags", List.of("a"));
        assertEquals(Map.of("environment", "PROD", "days", "30", "critical", "true"), support.metadataOf(secret(meta)));
        assertEquals(Map.of(), support.metadataOf(secret(null)));
    }

    @Test
    void providerMetaFilter_addsTypeToPolicyMetadata() {
        assertEquals(Map.of("type", "API_KEY", "environment", "PROD"),
                support.providerMetaFilter("API_KEY", Map.of("environment", "PROD")));
        assertEquals(Map.of("type", "API_KEY"), support.providerMetaFilter("API_KEY", null));
    }

    private static Secret secret(Map<String, Object> providerMeta) {
        return Secret.builder().name("s").providerMeta(providerMeta).build();
    }
}
