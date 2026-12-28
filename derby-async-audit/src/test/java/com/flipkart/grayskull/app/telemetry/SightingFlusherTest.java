package com.flipkart.grayskull.app.telemetry;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flipkart.grayskull.spi.models.K8sSecretRef;
import com.flipkart.grayskull.spi.models.Secret;
import com.flipkart.grayskull.spi.models.Sighting;
import com.flipkart.grayskull.spi.models.SightingEvent;
import com.flipkart.grayskull.spi.repositories.SecretRepository;
import com.flipkart.grayskull.spi.repositories.SightingRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SightingFlusherTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final SightingCheckpointStore checkpointStore = mock();
    private final SecretRepository secretRepository = mock();
    private final SightingRepository sightingRepository = mock();
    private Connection connection;
    private DerbySightingRecorder recorder;
    private SightingFlusher flusher;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:derby:memory:flush-" + UUID.randomUUID() + ";create=true");
        recorder = new DerbySightingRecorder(connection, new TelemetryProperties(), objectMapper, new SimpleMeterRegistry());
        recorder.init();
        flusher = new SightingFlusher(connection, "node-1", 2, objectMapper, checkpointStore, secretRepository,
                sightingRepository, new SimpleMeterRegistry());
        when(secretRepository.findActiveByProjectAndNames(any()))
                .thenReturn(List.of(Secret.builder().id("sec-1").projectId("p").name("s").build()));
    }

    private static SightingEvent.SightingEventBuilder heartbeat(long ts, int version) {
        return SightingEvent.builder().source(SightingEvent.Source.HEARTBEAT).caller(SightingEvent.Caller.SDK_POD)
                .projectId("p").secretName("s").version(version).timestamp(ts)
                .cluster("hyd-prod").ns("payments").kind("Deployment").name("payment-api")
                .principal("sdk-app").host("10.0.0.1");
    }

    private int rows() throws SQLException {
        try (ResultSet rs = connection.createStatement().executeQuery("SELECT COUNT(*) FROM access_events")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void collapsesUpsertsSavesCheckpointAndDeletesTheFlushedRows() throws Exception {
        recorder.record(heartbeat(2_000, 7).refreshHookAppliedVersion(7).build());
        recorder.record(heartbeat(1_000, 7).build());

        assertEquals(2, flusher.flushOnce());

        ArgumentCaptor<List<Sighting>> captor = ArgumentCaptor.forClass(List.class);
        verify(sightingRepository).upsertSightings(captor.capture());
        assertEquals(1, captor.getValue().size());
        Sighting sighting = captor.getValue().get(0);
        assertEquals("sec-1|7|hyd-prod/payments/Deployment/payment-api", sighting.getId());
        assertEquals("sec-1", sighting.getSecretRef());
        assertEquals(Sighting.SDK_HOOK, sighting.getConsumption());
        assertEquals(7, sighting.getRefreshHookAppliedVersion());
        assertEquals(Instant.ofEpochMilli(1_000), sighting.getFirstSeen());
        assertEquals(Instant.ofEpochMilli(2_000), sighting.getLastSeen());
        assertEquals("payment-api", sighting.getWorkload().getName());
        verify(checkpointStore).save("node-1", 2L);
        assertEquals(0, rows());
        assertEquals(0, flusher.flushOnce());
    }

    @Test
    void readsOnlyRowsAfterTheCheckpointInBatches() throws Exception {
        for (int version = 1; version <= 3; version++) {
            recorder.record(heartbeat(version, version).build());
        }
        // batch size is 2: first round reads rows 1-2
        assertEquals(2, flusher.flushOnce());
        assertEquals(1, rows());
        when(checkpointStore.load("node-1")).thenReturn(2L);
        assertEquals(1, flusher.flushOnce());
        assertEquals(0, rows());
    }

    @Test
    void vmAndApiCallersAreNamedPrincipalAtHost() {
        Collapser.Group vm = Collapser.collapse(List.of(SightingEvent.builder().caller(SightingEvent.Caller.SDK_VM)
                .projectId("p").secretName("s").version(3).timestamp(5).principal("sdk-app").host("vm-1").build())).get(0);
        Sighting sighting = SightingFlusher.toSighting(vm, "sec-1");
        assertEquals("sdk-app@vm-1", sighting.getWorkload().getName());
        assertNull(sighting.getWorkload().getCluster());
        assertEquals(Sighting.VM, sighting.getConsumption());
        assertEquals("sec-1|3|sdk-app@vm-1", sighting.getId());

        assertEquals(Sighting.API, SightingFlusher.consumption(SightingEvent.Caller.API, null));
        assertEquals(Sighting.SDK_NO_HOOK, SightingFlusher.consumption(SightingEvent.Caller.SDK_POD, null));
    }

    @Test
    @SuppressWarnings("unchecked")
    void webhookRowsGoToTheK8sSecretMappingNotToSightings() throws Exception {
        recorder.record(SightingEvent.builder().source(SightingEvent.Source.WEBHOOK).caller(SightingEvent.Caller.WEBHOOK)
                .projectId("p").secretName("s").version(7).timestamp(9_000)
                .cluster("hyd-prod").ns("payments").k8sSecretName("payment-db").build());

        flusher.flushOnce();

        ArgumentCaptor<List<K8sSecretRef>> captor = ArgumentCaptor.forClass(List.class);
        verify(sightingRepository).upsertK8sSecrets(captor.capture());
        K8sSecretRef ref = captor.getValue().get(0);
        assertEquals("sec-1", ref.getSecretRef());
        assertEquals("payment-db", ref.getName());
        assertEquals(7, ref.getVersion());
        assertEquals(K8sSecretRef.SOURCE_WEBHOOK, ref.getSource());
        ArgumentCaptor<List<Sighting>> sightings = ArgumentCaptor.forClass(List.class);
        verify(sightingRepository).upsertSightings(sightings.capture());
        assertEquals(0, sightings.getValue().size());
    }

    @Test
    void unknownSecretsAreDroppedAndUnreadableRowsDoNotBlockTheRest() throws Exception {
        when(secretRepository.findActiveByProjectAndNames(any())).thenReturn(List.of());
        connection.createStatement().execute("INSERT INTO access_events (event) VALUES ('not json')");
        recorder.record(heartbeat(1, 1).build());

        assertEquals(2, flusher.flushOnce());

        assertEquals(0, rows());
        ArgumentCaptor<List<Sighting>> captor = ArgumentCaptor.forClass(List.class);
        verify(sightingRepository).upsertSightings(captor.capture());
        assertEquals(0, captor.getValue().size());
    }

    @Test
    void aStaleCheckpointAheadOfEveryRowIsReset() throws Exception {
        when(checkpointStore.load("node-1")).thenReturn(500L);
        recorder.record(heartbeat(1, 1).build()); // id 1 < checkpoint 500: skipped until reset

        assertEquals(0, flusher.flushOnce());

        verify(checkpointStore).save("node-1", 0L);
        verify(sightingRepository, never()).upsertSightings(any());
    }
}
