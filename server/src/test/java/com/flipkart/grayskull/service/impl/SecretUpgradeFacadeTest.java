package com.flipkart.grayskull.service.impl;

import com.flipkart.grayskull.models.dto.request.UpdateProviderMetaRequest;
import com.flipkart.grayskull.models.dto.request.UpgradeSecretDataRequest;
import com.flipkart.grayskull.models.dto.response.UpgradeSecretDataResponse;
import com.flipkart.grayskull.service.interfaces.SecretService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SecretUpgradeFacadeTest {

    private final SecretService secretService = mock(SecretService.class);
    private final SecretUpgradeFacade facade = new SecretUpgradeFacade(secretService);

    private UpgradeSecretDataRequest request(Map<String, Object> providerMeta) {
        UpgradeSecretDataRequest request = new UpgradeSecretDataRequest("pub", "priv");
        request.setProviderMeta(providerMeta);
        return request;
    }

    @Test
    @DisplayName("runs the whole unit in a single transaction")
    void isTransactional() throws NoSuchMethodException {
        assertThat(SecretUpgradeFacade.class
                .getMethod("upgrade", String.class, String.class, UpgradeSecretDataRequest.class)
                .isAnnotationPresent(Transactional.class)).isTrue();
    }

    @Test
    @DisplayName("upgrades first, then applies the same providerMeta (merge semantics preserved)")
    void upgradesThenUpdatesMeta() {
        UpgradeSecretDataResponse response = new UpgradeSecretDataResponse();
        when(secretService.upgradeSecretData(any(), any(), any())).thenReturn(response);
        Map<String, Object> meta = new HashMap<>();
        meta.put("type", "KEY_PAIR");
        meta.put("team", null);

        UpgradeSecretDataResponse result = facade.upgrade("p", "n", request(meta));

        assertThat(result).isSameAs(response);
        InOrder order = inOrder(secretService);
        order.verify(secretService).upgradeSecretData(any(), any(), any());
        order.verify(secretService).updateProviderMeta("p", "n", new UpdateProviderMetaRequest(meta));
    }

    @Test
    @DisplayName("does not touch metadata when providerMeta is absent or empty")
    void skipsMetaWhenAbsent() {
        facade.upgrade("p", "n", request(null));
        facade.upgrade("p", "n", request(Map.of()));

        verify(secretService, never()).updateProviderMeta(any(), any(), any());
    }

    @Test
    @DisplayName("a metadata rejection (e.g. destination type rules) propagates so the transaction rolls back the upgrade")
    void metaFailurePropagates() {
        when(secretService.updateProviderMeta(any(), any(), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "public part is mandatory"));

        assertThatThrownBy(() -> facade.upgrade("p", "n", request(Map.of("type", "KEY_PAIR"))))
                .isInstanceOf(ResponseStatusException.class);
        verify(secretService).upgradeSecretData(any(), any(), any());
    }

    @Test
    @DisplayName("a failed upgrade never reaches the metadata update")
    void upgradeFailureSkipsMeta() {
        when(secretService.upgradeSecretData(any(), any(), any())).thenThrow(new IllegalStateException("boom"));

        assertThatThrownBy(() -> facade.upgrade("p", "n", request(Map.of("type", "KEY_PAIR"))))
                .isInstanceOf(IllegalStateException.class);
        verify(secretService, never()).updateProviderMeta(any(), any(), any());
    }
}
