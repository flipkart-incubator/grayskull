package com.flipkart.grayskull.spi.repositories;

import com.flipkart.grayskull.spi.models.Secret;
import com.flipkart.grayskull.spi.models.enums.LifecycleState;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class SecretRepositoryTest {

    private final SecretRepository repository = mock(SecretRepository.class, CALLS_REAL_METHODS);

    @Test
    void findActiveByProviderMeta_filtersInMemoryAndLimits() {
        Secret match1 = secret("a", Map.of("type", "API_KEY", "environment", "PROD"));
        Secret match2 = secret("b", Map.of("type", "API_KEY", "environment", "PROD", "days", 30));
        Secret otherEnv = secret("c", Map.of("type", "API_KEY", "environment", "NON_PROD"));
        Secret noMeta = secret("d", null);
        Map<String, Object> missingType = new HashMap<>();
        missingType.put("environment", "PROD");
        Secret noType = secret("e", missingType);
        doReturn(5L).when(repository).countByProjectIdAndState("p", LifecycleState.ACTIVE);
        doReturn(List.of(match1, otherEnv, noMeta, noType, match2)).when(repository)
                .findByProjectIdAndState("p", LifecycleState.ACTIVE, 0, 5);

        Map<String, String> filter = Map.of("type", "API_KEY", "environment", "PROD");
        assertEquals(List.of(match1, match2), repository.findActiveByProviderMeta("p", filter, 10));
        assertEquals(List.of(match1), repository.findActiveByProviderMeta("p", filter, 1));
    }

    @Test
    void findActiveByProviderMeta_emptyProject() {
        doReturn(0L).when(repository).countByProjectIdAndState("empty", LifecycleState.ACTIVE);
        assertEquals(List.of(), repository.findActiveByProviderMeta("empty", Map.of("type", "X"), 10));
        verify(repository, never()).findByProjectIdAndState(anyString(), any(), anyInt(), anyInt());
    }

    private static Secret secret(String name, Map<String, Object> providerMeta) {
        return Secret.builder().name(name).providerMeta(providerMeta).build();
    }
}
