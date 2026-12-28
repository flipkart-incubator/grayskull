package com.flipkart.grayskull.service.impl;

import com.flipkart.grayskull.models.dto.request.HeldSecret;
import com.flipkart.grayskull.service.utils.AuthnUtil;
import com.flipkart.grayskull.spi.SightingRecorder;
import com.flipkart.grayskull.spi.models.SightingEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@DisplayName("HeartbeatServiceImpl Unit Tests")
class HeartbeatServiceImplTest {

    private final SightingRecorder recorder = mock(SightingRecorder.class);
    private final AuthnUtil authnUtil = mock(AuthnUtil.class);
    private final HeartbeatServiceImpl service = new HeartbeatServiceImpl(recorder, authnUtil);

    private List<SightingEvent> recorded(int expected) {
        ArgumentCaptor<SightingEvent> captor = ArgumentCaptor.forClass(SightingEvent.class);
        verify(recorder, times(expected)).record(captor.capture());
        return captor.getAllValues();
    }

    @Test
    @DisplayName("Pod: one heartbeat event per entry, workload from the header, host from the client address")
    void podHeartbeat() {
        when(authnUtil.getCurrentUsername()).thenReturn("service:payment-api");

        service.recordHeartbeat("v1::hyd-prod::payments::Deployment::payment-api", "10.0.0.7", List.of(
                new HeldSecret("payments", "db-password", 7, 7),
                new HeldSecret("payments", "api-key", 3, null)));

        List<SightingEvent> events = recorded(2);
        SightingEvent first = events.get(0);
        assertThat(first.getSource()).isEqualTo(SightingEvent.Source.HEARTBEAT);
        assertThat(first.getCaller()).isEqualTo(SightingEvent.Caller.SDK_POD);
        assertThat(first.getProjectId()).isEqualTo("payments");
        assertThat(first.getSecretName()).isEqualTo("db-password");
        assertThat(first.getVersion()).isEqualTo(7);
        assertThat(first.getRefreshHookAppliedVersion()).isEqualTo(7);
        assertThat(first.getCluster()).isEqualTo("hyd-prod");
        assertThat(first.getNs()).isEqualTo("payments");
        assertThat(first.getKind()).isEqualTo("Deployment");
        assertThat(first.getName()).isEqualTo("payment-api");
        assertThat(first.getPrincipal()).isEqualTo("service:payment-api");
        assertThat(first.getHost()).isEqualTo("10.0.0.7");
        assertThat(first.getTimestamp()).isPositive();
        assertThat(events.get(1).getRefreshHookAppliedVersion()).isNull();
    }

    @Test
    @DisplayName("VM: the host is the hostname from the header, not the client address")
    void vmHeartbeat() {
        when(authnUtil.getCurrentUsername()).thenReturn("sdk-app");

        service.recordHeartbeat("vm-host-1", "10.0.0.7", List.of(new HeldSecret("p", "s", 1, null)));

        SightingEvent event = recorded(1).get(0);
        assertThat(event.getCaller()).isEqualTo(SightingEvent.Caller.SDK_VM);
        assertThat(event.getHost()).isEqualTo("vm-host-1");
        assertThat(event.getPrincipal()).isEqualTo("sdk-app");
    }

    @Test
    @DisplayName("Raw API caller: principal and client address")
    void apiHeartbeat() {
        when(authnUtil.getCurrentUsername()).thenReturn("user1");

        service.recordHeartbeat(null, "10.0.0.7", List.of(new HeldSecret("p", "s", 1, null)));

        SightingEvent event = recorded(1).get(0);
        assertThat(event.getCaller()).isEqualTo(SightingEvent.Caller.API);
        assertThat(event.getHost()).isEqualTo("10.0.0.7");
        assertThat(event.getPrincipal()).isEqualTo("user1");
    }
}
