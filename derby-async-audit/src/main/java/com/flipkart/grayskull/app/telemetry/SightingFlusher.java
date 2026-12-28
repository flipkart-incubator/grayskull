package com.flipkart.grayskull.app.telemetry;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flipkart.grayskull.app.audit.AuditProperties;
import com.flipkart.grayskull.spi.models.K8sSecretRef;
import com.flipkart.grayskull.spi.models.Secret;
import com.flipkart.grayskull.spi.models.Sighting;
import com.flipkart.grayskull.spi.models.SightingEvent;
import com.flipkart.grayskull.spi.repositories.SecretRepository;
import com.flipkart.grayskull.spi.repositories.SightingRepository;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Flush path: reads rows after this pod's checkpoint, collapses them, upserts them into {@code sightings} and
 * {@code k8s_secret_mapping}, saves the checkpoint in MongoDB and deletes the flushed rows. A row sent twice (crash
 * between upsert and checkpoint) is harmless because the upserts are idempotent.
 */
@Slf4j
public class SightingFlusher {

    static final String FLUSH_ERROR_METRIC = "sighting-flush-error";

    private final Connection connection;
    private final String nodeName;
    private final int batchSize;
    private final ObjectMapper objectMapper;
    private final SightingCheckpointStore checkpointStore;
    private final SecretRepository secretRepository;
    private final SightingRepository sightingRepository;
    private final MeterRegistry meterRegistry;

    public SightingFlusher(AuditProperties auditProperties, TelemetryProperties properties, ObjectMapper objectMapper,
                           SightingCheckpointStore checkpointStore, SecretRepository secretRepository,
                           SightingRepository sightingRepository, MeterRegistry meterRegistry) throws SQLException {
        this(DriverManager.getConnection(auditProperties.getDerbyUrl()), auditProperties.getNodeName(),
                properties.getFlushBatchSize(), objectMapper, checkpointStore, secretRepository, sightingRepository,
                meterRegistry);
    }

    SightingFlusher(Connection connection, String nodeName, int batchSize, ObjectMapper objectMapper,
                    SightingCheckpointStore checkpointStore, SecretRepository secretRepository,
                    SightingRepository sightingRepository, MeterRegistry meterRegistry) {
        this.connection = connection;
        this.nodeName = nodeName;
        this.batchSize = batchSize;
        this.objectMapper = objectMapper;
        this.checkpointStore = checkpointStore;
        this.secretRepository = secretRepository;
        this.sightingRepository = sightingRepository;
        this.meterRegistry = meterRegistry;
    }

    /** Flushes one batch of at most {@code batchSize} rows; returns how many rows it read. */
    public int flushOnce() throws SQLException {
        long checkpoint = readCheckpoint();
        List<SightingEvent> events = new ArrayList<>();
        long maxId = checkpoint;
        int rows = 0;
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT id, event FROM access_events WHERE id > ? ORDER BY id FETCH FIRST ? ROWS ONLY")) {
            statement.setLong(1, checkpoint);
            statement.setInt(2, batchSize);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    rows++;
                    maxId = resultSet.getLong(1);
                    try {
                        events.add(objectMapper.readValue(resultSet.getString(2), SightingEvent.class));
                    } catch (Exception e) {
                        // A row that cannot be read never will; skip it so it does not block the rows behind it.
                        log.error("Skipping unreadable access event {}", maxId, e);
                        meterRegistry.counter(FLUSH_ERROR_METRIC, "exception", "deserialize").increment();
                    }
                }
            }
        }
        if (rows == 0) {
            resetCheckpointIfStale(checkpoint);
            return 0;
        }
        write(events);
        saveCheckpoint(maxId);
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM access_events WHERE id <= ?")) {
            statement.setLong(1, maxId);
            statement.execute();
        }
        return rows;
    }

    private void write(List<SightingEvent> events) {
        List<Collapser.Group> groups = Collapser.collapse(events);
        Map<String, String> secretIds = resolveSecretIds(groups);
        List<Sighting> sightings = new ArrayList<>();
        List<K8sSecretRef> k8sSecrets = new ArrayList<>();
        for (Collapser.Group group : groups) {
            SightingEvent event = group.event;
            String secretId = secretIds.get(secretKey(event.getProjectId(), event.getSecretName()));
            if (secretId == null) {
                continue; // the secret is gone or never existed: nothing to attribute the read to
            }
            if (event.getCaller() == SightingEvent.Caller.WEBHOOK) {
                k8sSecrets.add(K8sSecretRef.builder()
                        .secretRef(secretId).cluster(event.getCluster()).ns(event.getNs()).name(event.getK8sSecretName())
                        .version(group.latestVersion).lastSeen(Instant.ofEpochMilli(group.lastSeen))
                        .source(K8sSecretRef.SOURCE_WEBHOOK).build());
            } else {
                sightings.add(toSighting(group, secretId));
            }
        }
        sightingRepository.upsertSightings(sightings);
        sightingRepository.upsertK8sSecrets(k8sSecrets);
    }

    static Sighting toSighting(Collapser.Group group, String secretId) {
        SightingEvent event = group.event;
        boolean pod = event.getCaller() == SightingEvent.Caller.SDK_POD;
        Sighting.Workload workload = pod
                ? new Sighting.Workload(event.getCluster(), event.getNs(), event.getKind(), event.getName())
                : new Sighting.Workload(null, null, null, Collapser.callerKey(event));
        return Sighting.builder()
                .id(secretId + '|' + event.getVersion() + '|' + Collapser.callerKey(event))
                .secretRef(secretId)
                .version(event.getVersion())
                .workload(workload)
                .consumption(consumption(event.getCaller(), group.refreshHookAppliedVersion))
                .refreshHookAppliedVersion(group.refreshHookAppliedVersion)
                .firstSeen(Instant.ofEpochMilli(group.firstSeen))
                .lastSeen(Instant.ofEpochMilli(group.lastSeen))
                .build();
    }

    static String consumption(SightingEvent.Caller caller, Integer refreshHookAppliedVersion) {
        return switch (caller) {
            case SDK_POD -> refreshHookAppliedVersion != null ? Sighting.SDK_HOOK : Sighting.SDK_NO_HOOK;
            case SDK_VM -> Sighting.VM;
            default -> Sighting.API;
        };
    }

    private Map<String, String> resolveSecretIds(List<Collapser.Group> groups) {
        Map<String, List<String>> projectToNames = new HashMap<>();
        for (Collapser.Group group : groups) {
            List<String> names = projectToNames.computeIfAbsent(group.event.getProjectId(), p -> new ArrayList<>());
            if (!names.contains(group.event.getSecretName())) {
                names.add(group.event.getSecretName());
            }
        }
        Map<String, String> ids = new HashMap<>();
        for (Secret secret : secretRepository.findActiveByProjectAndNames(projectToNames)) {
            ids.put(secretKey(secret.getProjectId(), secret.getName()), secret.getId());
        }
        return ids;
    }

    private static String secretKey(String projectId, String secretName) {
        return projectId + '/' + secretName;
    }

    private long readCheckpoint() {
        return checkpointStore.load(nodeName);
    }

    private void saveCheckpoint(long maxId) {
        checkpointStore.save(nodeName, maxId);
    }

    /** If the Derby directory was wiped the ids restart at 1, so a checkpoint ahead of every row would skip them all. */
    private void resetCheckpointIfStale(long checkpoint) throws SQLException {
        if (checkpoint == 0) {
            return;
        }
        try (PreparedStatement statement = connection.prepareStatement("SELECT MAX(id) FROM access_events")) {
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    long max = resultSet.getLong(1);
                    if (!resultSet.wasNull() && max < checkpoint) {
                        log.warn("Checkpoint {} is ahead of the newest row {}; resetting", checkpoint, max);
                        saveCheckpoint(0);
                    }
                }
            }
        }
    }
}
