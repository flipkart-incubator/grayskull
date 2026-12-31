package com.flipkart.grayskull.audit.mysql;

import com.flipkart.grayskull.BaseIntegrationTest;
import com.flipkart.grayskull.audit.mysql.entity.AuditEntryRow;
import com.flipkart.grayskull.audit.mysql.repository.AuditEntryRowRepository;
import com.flipkart.grayskull.audit.relay.AuditOutboxRelayer;
import com.flipkart.grayskull.entities.AuditOutboxEntity;
import com.flipkart.grayskull.entities.AuditSyncStatus;
import com.flipkart.grayskull.mappers.AuditOutboxMapper;
import com.flipkart.grayskull.spi.AuditFlushStore;
import com.flipkart.grayskull.spi.models.AuditEntry;
import com.flipkart.grayskull.spimpl.repositories.mongo.AuditOutboxMongoRepository;
import com.flipkart.grayskull.spi.repositories.AuditEntryRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;
import static com.flipkart.grayskull.controllers.GrayskullUserRequestPostProcessor.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end check of the MySQL audit store against real MySQL and MongoDB containers:
 * outbox + relayer, the Derby flush target, idempotent inserts and the paged audit API.
 */
class MysqlAuditStorageIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private MongoTemplate mongoTemplate;
    @Autowired
    private AuditOutboxRelayer relayer;
    @Autowired
    private AuditEntryRowRepository rowRepository;
    @Autowired
    private MysqlAuditStore store;
    @Autowired
    private MysqlAuditFlushStore flushStore;
    @Autowired
    private AuditEntryRepository auditEntryRepository;

    @Autowired
    private AuditOutboxMongoRepository outboxRepository;

    @Autowired
    private AuditOutboxMapper outboxMapper;

    @Test
    void writeAudit_goesThroughOutbox_andRelayerCopiesItOnce() throws Exception {
        String project = "mysql-audit-" + UUID.randomUUID();
        performCreateSecret(project, "secret-a", "value", "admin").andExpect(status().isOk());

        List<AuditOutboxEntity> outbox = mongoTemplate.find(query(where("projectId").is(project)), AuditOutboxEntity.class);
        assertThat(outbox).singleElement().satisfies(entry -> {
            assertThat(entry.getSyncStatus()).isEqualTo(AuditSyncStatus.PENDING);
            assertThat(UUID.fromString(entry.getId())).isNotNull(); // the audit id, assigned when it was queued
            assertThat(entry.getAction()).isEqualTo("CREATE_SECRET");
        });

        relayer.tick();

        AuditOutboxEntity synced = mongoTemplate.findById(outbox.get(0).getId(), AuditOutboxEntity.class);
        assertThat(synced.getSyncStatus()).isEqualTo(AuditSyncStatus.SYNCED);
        assertThat(rowsOf(project)).singleElement().satisfies(row -> {
            assertThat(row.getAuditId()).isEqualTo(outbox.get(0).getId());
            assertThat(row.getSeq()).isPositive(); // assigned by MySQL
        });

        // re-sending the same entry (e.g. after a crash before it was marked SYNCED) is a no-op
        auditEntryRepository.saveAll(List.of(outbox.get(0)));
        assertThat(rowsOf(project)).hasSize(1);
    }

    @Test
    void readAudit_isStoredInMysql() throws Exception {
        String project = "mysql-read-" + UUID.randomUUID();
        performCreateSecret(project, "secret-r", "value", "admin").andExpect(status().isOk());
        performReadSecretValue(project, "secret-r", "admin").andExpect(status().isOk());

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(rowsOf(project)).anySatisfy(row -> assertThat(row.getAction()).isEqualTo("READ_SECRET")));
    }

    @Test
    void derbyFlush_storesRowsWithCheckpoint_andSkipsResentRows() {
        String node = "it-node-" + UUID.randomUUID();
        String project = "mysql-flush-" + UUID.randomUUID();
        List<AuditEntry> batch = List.of(bufferedReadAudit(node, project, 1), bufferedReadAudit(node, project, 2));
        assertThat(flushStore.lastCheckpointUpdate(node)).isEmpty();

        flushStore.commitBatch(node, batch, 2);

        assertThat(flushStore.lastCheckpointUpdate(node)).isPresent();
        assertThat(rowsOf(project)).hasSize(2);

        // a crash after the commit but before the Derby rows were deleted re-sends the batch
        flushStore.commitBatch(node, batch, 2);
        assertThat(rowsOf(project)).hasSize(2);

        flushStore.deleteCheckpoint(node);
        assertThat(flushStore.lastCheckpointUpdate(node)).isEmpty();
    }

    @Test
    void derbyFlush_rowMysqlRejects_isDroppedWithoutBlockingTheBatchOrTheCheckpoint() {
        String node = "it-node-" + UUID.randomUUID();
        String project = "mysql-flush-bad-" + UUID.randomUUID();
        AuditEntry good1 = bufferedReadAudit(node, project, 1);
        AuditEntry bad = bufferedReadAudit(node, project, 2);
        bad.setUserId("u".repeat(300)); // user_id is VARCHAR(255); the auth provider does not limit it
        AuditEntry good2 = bufferedReadAudit(node, project, 3);

        flushStore.commitBatch(node, List.of(good1, bad, good2), 3);

        assertThat(rowsOf(project)).extracting(AuditEntryRow::getAuditId)
                .containsExactlyInAnyOrder(good1.getId(), good2.getId());
        assertThat(flushStore.lastCheckpointUpdate(node)).isPresent();
    }

    @Test
    void relayer_rowMysqlRejects_isIsolatedAndParked_whileHealthyRowsSync() {
        String project = "mysql-relay-bad-" + UUID.randomUUID();
        AuditEntry good = bufferedReadAudit("n", project, 1);
        AuditEntry bad = bufferedReadAudit("n", project, 2);
        bad.setUserId("u".repeat(300));
        outboxRepository.insert(List.of(outboxMapper.toPendingEntry(bad), outboxMapper.toPendingEntry(good)));

        for (int run = 0; run < 3; run++) { // maxRetries is 3 by default
            relayer.tick();
        }

        assertThat(mongoTemplate.findById(good.getId(), AuditOutboxEntity.class).getSyncStatus()).isEqualTo(AuditSyncStatus.SYNCED);
        AuditOutboxEntity parked = mongoTemplate.findById(bad.getId(), AuditOutboxEntity.class);
        assertThat(parked.getSyncStatus()).isEqualTo(AuditSyncStatus.FAILED);
        assertThat(rowsOf(project)).extracting(AuditEntryRow::getAuditId).containsExactly(good.getId());
    }

    @Test
    void offsetPaging_returnsEveryEntryOnceNewestFirst_includingEntriesOlderThanSixMonths() throws Exception {
        String project = "mysql-paging-" + UUID.randomUUID();
        Instant base = Instant.now().minus(Duration.ofDays(400)).truncatedTo(ChronoUnit.SECONDS);
        List<AuditEntry> entries = new ArrayList<>();
        for (int i = 0; i < 250; i++) {
            entries.add(AuditEntry.builder().id(UUID.randomUUID().toString()).projectId(project).resourceType("SECRET")
                    .resourceName("s").action("READ_SECRET").userId("admin")
                    .timestamp(base.plus(Duration.ofDays(i / 2))) // pairs share a timestamp; spans 400 to ~275 days ago
                    .metadata(new HashMap<>()).build());
        }
        Collections.shuffle(entries, new Random(42));
        store.insertMissing(entries);

        List<Instant> seen = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (int offset = 0; offset < 250; offset += 75) { // odd page size: page edges split pairs with equal timestamps
            String body = mockMvc.perform(get("/v1/audit/projects/{projectId}", project).with(user("admin"))
                            .param("offset", String.valueOf(offset)).param("limit", "75"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat((Integer) JsonPath.read(body, "$.data.total")).isEqualTo(250);
            List<String> timestamps = JsonPath.read(body, "$.data.entries[*].timestamp");
            timestamps.forEach(t -> seen.add(Instant.parse(t)));
            ids.addAll(JsonPath.read(body, "$.data.entries[*].id"));
        }

        assertThat(seen).hasSize(250);
        assertThat(ids).hasSize(250);
        assertThat(seen).isSortedAccordingTo(Comparator.reverseOrder());
        assertThat(seen.get(seen.size() - 1)).isEqualTo(base);
    }

    @Test
    void globalAudits_filterByProjectActionAndAfterTimestamp() throws Exception {
        String project = "mysql-global-" + UUID.randomUUID();
        Instant base = Instant.now().minus(Duration.ofDays(300)).truncatedTo(ChronoUnit.SECONDS);
        List<AuditEntry> entries = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            entries.add(AuditEntry.builder().id(UUID.randomUUID().toString()).projectId(project).resourceType("SECRET")
                    .resourceName("s").action(i % 2 == 0 ? "READ_SECRET" : "CREATE_SECRET").userId("admin")
                    .timestamp(base.plusSeconds(i)).build());
        }
        store.insertMissing(entries);

        var request = get("/v1/audit").with(user("admin")).param("projectId", project).param("action", "READ_SECRET")
                .param("afterTimestamp", base.plusSeconds(2).toString());
        String body = mockMvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        List<String> timestamps = JsonPath.read(body, "$.data.entries[*].timestamp");
        assertThat(timestamps).extracting(Instant::parse)
                .containsExactly(base.plusSeconds(8), base.plusSeconds(6), base.plusSeconds(4));
        assertThat((Integer) JsonPath.read(body, "$.data.total")).isEqualTo(3);
    }

    /** A read audit as the Derby flush hands it over: its audit id plus the log id {@code node.rowId.timestamp}. */
    private static AuditEntry bufferedReadAudit(String node, String project, long derbyRowId) {
        Instant timestamp = Instant.now();
        Map<String, String> metadata = new HashMap<>();
        metadata.put(AuditFlushStore.LOG_ID_KEY, node + "." + derbyRowId + "." + timestamp);
        return AuditEntry.builder().id(UUID.randomUUID().toString()).projectId(project).resourceType("SECRET").resourceName("s").action("READ_SECRET")
                .userId("admin").timestamp(timestamp).metadata(metadata).build();
    }

    private List<AuditEntryRow> rowsOf(String project) {
        return rowRepository.findAll().stream().filter(row -> project.equals(row.getProjectId())).toList();
    }
}
