package com.flipkart.grayskull.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flipkart.grayskull.app.audit.AuditProperties;
import com.flipkart.grayskull.app.audit.DerbyAsyncAuditLogger;
import com.flipkart.grayskull.audit.mysql.MysqlAuditFlushStore;
import com.flipkart.grayskull.audit.mysql.entity.AuditEntryRow;
import com.flipkart.grayskull.audit.mysql.repository.AuditEntryRowRepository;
import com.flipkart.grayskull.spi.AuditFlushStore;
import com.flipkart.grayskull.spi.models.AuditEntry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;

import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The read-audit path end to end with the real wiring: embedded Derby buffer, the MySQL flush store (real MySQL
 * container), restarts of the buffer, crashes between the MySQL commit and the Derby delete, and MySQL outages.
 * Each test builds its own buffer (its own in-memory Derby and node name), so it does not depend on the scheduler.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class DerbyAuditFlowTest {

    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private MysqlAuditFlushStore realStore;
    @Autowired
    private AuditEntryRowRepository rows;

    private DerbyAsyncAuditLogger buffer(String database, AuditFlushStore store) throws SQLException {
        AuditProperties properties = new AuditProperties("memory:" + database, "node-" + database, 100, "1m", Duration.ZERO);
        DerbyAsyncAuditLogger logger = new DerbyAsyncAuditLogger(properties, objectMapper, new SimpleMeterRegistry(), store);
        logger.init();
        return logger;
    }

    private static AuditEntry readAudit(String project, String id) {
        Map<String, String> metadata = new HashMap<>(Map.of("publicPart", "pub", "note", "ünïcode ✓"));
        return AuditEntry.builder().id(id).projectId(project).resourceType("SECRET").resourceName("s").resourceVersion(3)
                .action("READ_SECRET").userId("user:jane").actorId("actor").ips(new HashMap<>(Map.of("Remote-Conn-Addr", "10.0.0.1")))
                .metadata(metadata).timestamp(Instant.now().truncatedTo(ChronoUnit.MICROS)).build();
    }

    private List<AuditEntryRow> rowsOf(String project) {
        return rows.findAll().stream().filter(r -> project.equals(r.getProjectId())).toList();
    }

    @Test
    void logThenFlush_storesEachAuditOnceWithItsIdAndEveryField_andAnEmptyFlushStoresNothing() throws Exception {
        String db = "flow-" + UUID.randomUUID();
        String project = "derby-flow-" + UUID.randomUUID();
        DerbyAsyncAuditLogger logger = buffer(db, realStore);
        List<AuditEntry> logged = List.of(readAudit(project, UUID.randomUUID().toString()), readAudit(project, UUID.randomUUID().toString()),
                readAudit(project, UUID.randomUUID().toString()));
        logged.forEach(logger::log);

        assertThat(logger.commitBatchToDb()).isEqualTo(3);
        assertThat(logger.commitBatchToDb()).isZero();

        assertThat(rowsOf(project)).extracting(AuditEntryRow::getAuditId).containsExactlyInAnyOrderElementsOf(logged.stream().map(AuditEntry::getId).toList());
        AuditEntryRow row = rowsOf(project).get(0);
        assertThat(row.getIps()).containsEntry("Remote-Conn-Addr", "10.0.0.1");
        assertThat(row.getMetadata()).containsEntry("publicPart", "pub").containsEntry("note", "ünïcode ✓").doesNotContainKey("logId");
        assertThat(row.getResourceVersion()).isEqualTo(3);
        assertThat(row.getActorId()).isEqualTo("actor");
        assertThat(realStore.lastCheckpointUpdate("node-" + db)).isPresent();
    }

    @Test
    void crashAfterTheMysqlCommitButBeforeTheDerbyDelete_resendsOnRestart_withoutDuplicates() throws Exception {
        String db = "crash-" + UUID.randomUUID();
        String project = "derby-crash-" + UUID.randomUUID();
        AuditFlushStore crashing = new DelegatingStore(realStore) {
            @Override
            public void commitBatch(String nodeName, List<AuditEntry> entries, long maxId) {
                super.commitBatch(nodeName, entries, maxId);
                throw new IllegalStateException("pod killed before the Derby rows were deleted");
            }
        };
        DerbyAsyncAuditLogger beforeCrash = buffer(db, crashing);
        List<AuditEntry> logged = List.of(readAudit(project, UUID.randomUUID().toString()), readAudit(project, UUID.randomUUID().toString()));
        logged.forEach(beforeCrash::log);
        assertThatThrownBy(beforeCrash::commitBatchToDb).isInstanceOf(IllegalStateException.class);
        assertThat(rowsOf(project)).hasSize(2); // stored, but still buffered

        // the restarted pod opens the same buffer and sends everything that is still in it
        DerbyAsyncAuditLogger afterRestart = buffer(db, realStore);
        assertThat(afterRestart.commitBatchToDb()).isEqualTo(2);
        assertThat(afterRestart.commitBatchToDb()).isZero();

        assertThat(rowsOf(project)).extracting(AuditEntryRow::getAuditId).containsExactlyInAnyOrderElementsOf(logged.stream().map(AuditEntry::getId).toList());
    }

    @Test
    void entryBufferedBeforeAuditsHadAnId_getsAStableIdFromItsLogId_acrossARestart() throws Exception {
        String db = "legacy-" + UUID.randomUUID();
        String project = "derby-legacy-" + UUID.randomUUID();
        AuditFlushStore crashing = new DelegatingStore(realStore) {
            @Override
            public void commitBatch(String nodeName, List<AuditEntry> entries, long maxId) {
                super.commitBatch(nodeName, entries, maxId);
                throw new IllegalStateException("pod killed");
            }
        };
        DerbyAsyncAuditLogger beforeCrash = buffer(db, crashing);
        beforeCrash.log(readAudit(project, null));
        assertThatThrownBy(beforeCrash::commitBatchToDb).isInstanceOf(IllegalStateException.class);

        buffer(db, realStore).commitBatchToDb();

        assertThat(rowsOf(project)).singleElement().satisfies(row -> {
            String logId = row.getMetadata().get(AuditFlushStore.LOG_ID_KEY);
            assertThat(logId).startsWith("node-" + db + ".");
            assertThat(row.getAuditId()).isEqualTo(UUID.nameUUIDFromBytes(logId.getBytes(StandardCharsets.UTF_8)).toString());
        });
    }

    @Test
    void mysqlOutage_keepsEveryBufferedAudit_andTheNextFlushAfterRecoveryStoresThemAll() throws Exception {
        String db = "outage-" + UUID.randomUUID();
        String project = "derby-outage-" + UUID.randomUUID();
        boolean[] mysqlDown = {true};
        AuditFlushStore flaky = new DelegatingStore(realStore) {
            @Override
            public void commitBatch(String nodeName, List<AuditEntry> entries, long maxId) {
                if (mysqlDown[0]) {
                    throw new DataAccessResourceFailureException("mysql down");
                }
                super.commitBatch(nodeName, entries, maxId);
            }
        };
        DerbyAsyncAuditLogger logger = buffer(db, flaky);
        for (int i = 0; i < 5; i++) {
            logger.log(readAudit(project, UUID.randomUUID().toString()));
        }

        assertThatThrownBy(logger::commitBatchToDb).isInstanceOf(DataAccessResourceFailureException.class);
        assertThatThrownBy(logger::commitBatchToDb).isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(rowsOf(project)).isEmpty();

        mysqlDown[0] = false;
        assertThat(logger.commitBatchToDb()).isEqualTo(5);
        assertThat(rowsOf(project)).hasSize(5);
    }

    @Test
    void rowMysqlRejects_isDropped_andDoesNotBlockTheAuditsBehindItOrTheBuffer() throws Exception {
        String db = "bad-" + UUID.randomUUID();
        String project = "derby-bad-" + UUID.randomUUID();
        DerbyAsyncAuditLogger logger = buffer(db, realStore);
        AuditEntry before = readAudit(project, UUID.randomUUID().toString());
        AuditEntry bad = readAudit(project, UUID.randomUUID().toString());
        bad.setUserId("u".repeat(300)); // longer than the VARCHAR(255) column; the auth provider does not limit it
        AuditEntry after = readAudit(project, UUID.randomUUID().toString());
        logger.log(before);
        logger.log(bad);
        logger.log(after);

        assertThat(logger.commitBatchToDb()).isEqualTo(3);
        assertThat(logger.commitBatchToDb()).isZero(); // the bad row is gone from the buffer too, not retried forever

        assertThat(rowsOf(project)).extracting(AuditEntryRow::getAuditId).containsExactlyInAnyOrder(before.getId(), after.getId());
    }

    /** Forwards everything to the real flush store; tests override what they want to break. */
    private static class DelegatingStore implements AuditFlushStore {
        private final AuditFlushStore delegate;

        DelegatingStore(AuditFlushStore delegate) {
            this.delegate = delegate;
        }

        @Override
        public void commitBatch(String nodeName, List<AuditEntry> entries, long maxId) {
            delegate.commitBatch(nodeName, entries, maxId);
        }

        @Override
        public Optional<Instant> lastCheckpointUpdate(String nodeName) {
            return delegate.lastCheckpointUpdate(nodeName);
        }

        @Override
        public void deleteCheckpoint(String nodeName) {
            delegate.deleteCheckpoint(nodeName);
        }
    }
}
