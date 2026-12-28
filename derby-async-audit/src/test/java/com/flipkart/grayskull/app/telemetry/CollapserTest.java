package com.flipkart.grayskull.app.telemetry;

import com.flipkart.grayskull.spi.models.SightingEvent;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CollapserTest {

    private static SightingEvent.SightingEventBuilder pod(long ts, int version) {
        return SightingEvent.builder().source(SightingEvent.Source.BATCH).caller(SightingEvent.Caller.SDK_POD)
                .projectId("p").secretName("s").version(version).timestamp(ts)
                .cluster("c").ns("n").kind("Deployment").name("app").principal("sdk-app").host("10.0.0.1");
    }

    @Test
    void sameWorkloadSecretVersionCollapsesToEarliestAndLatest() {
        List<Collapser.Group> groups = Collapser.collapse(List.of(
                pod(300, 7).build(), pod(100, 7).build(),
                pod(200, 7).refreshHookAppliedVersion(6).build(),
                pod(250, 7).refreshHookAppliedVersion(7).build()));

        assertEquals(1, groups.size());
        Collapser.Group group = groups.get(0);
        assertEquals(100, group.firstSeen);
        assertEquals(300, group.lastSeen);
        assertEquals(7, group.refreshHookAppliedVersion);
    }

    @Test
    void differentVersionOrWorkloadStaySeparate() {
        List<Collapser.Group> groups = Collapser.collapse(List.of(
                pod(1, 7).build(), pod(2, 8).build(), pod(3, 7).name("other").build()));
        assertEquals(3, groups.size());
    }

    @Test
    void webhookCollapsesOnClusterNsAndK8sSecretAndKeepsLatestVersion() {
        SightingEvent.SightingEventBuilder webhook = SightingEvent.builder().source(SightingEvent.Source.WEBHOOK)
                .caller(SightingEvent.Caller.WEBHOOK).projectId("p").secretName("s")
                .cluster("c").ns("n").k8sSecretName("payment-db");
        List<Collapser.Group> groups = Collapser.collapse(List.of(
                webhook.version(6).timestamp(100).build(), webhook.version(7).timestamp(200).build(),
                webhook.version(6).timestamp(50).build(), webhook.k8sSecretName("other").version(1).timestamp(1).build()));

        assertEquals(2, groups.size());
        assertEquals(7, groups.get(0).latestVersion);
        assertEquals(200, groups.get(0).lastSeen);
    }

    @Test
    void callerKeyFollowsHowTheCallerIsIdentified() {
        assertEquals("c/n/Deployment/app", Collapser.callerKey(pod(1, 1).build()));
        assertEquals("c/n//app", Collapser.callerKey(pod(1, 1).kind(null).build()), "incomplete workloads are kept as sent");
        assertEquals("sdk-app@vm-1", Collapser.callerKey(SightingEvent.builder().caller(SightingEvent.Caller.SDK_VM)
                .principal("sdk-app").host("vm-1").build()));
        assertEquals("u@1.2.3.4", Collapser.callerKey(SightingEvent.builder().caller(SightingEvent.Caller.API)
                .principal("u").host("1.2.3.4").build()));
    }

    @Test
    void noHookVersionStaysNull() {
        assertNull(Collapser.collapse(List.of(pod(1, 1).build())).get(0).refreshHookAppliedVersion);
    }
}
