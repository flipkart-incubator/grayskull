package com.flipkart.grayskull.audit;

import com.flipkart.grayskull.BaseIntegrationTest;
import com.flipkart.grayskull.audit.mysql.MysqlAuditStore;
import com.flipkart.grayskull.audit.outbox.OutboxWriteAuditRecorder;
import com.flipkart.grayskull.audit.relay.AuditOutboxRelayer;
import com.flipkart.grayskull.entities.AuditOutboxEntity;
import com.flipkart.grayskull.entities.AuditSyncStatus;
import com.flipkart.grayskull.mappers.AuditOutboxMapper;
import com.flipkart.grayskull.models.dto.request.CreateSecretRequest;
import com.flipkart.grayskull.models.dto.request.SecretDataPayload;
import com.flipkart.grayskull.service.interfaces.SecretService;
import com.flipkart.grayskull.spi.authn.GrayskullAuthentication;
import com.flipkart.grayskull.spi.models.AuditEntry;
import com.flipkart.grayskull.spimpl.repositories.mongo.AuditOutboxMongoRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static com.flipkart.grayskull.controllers.GrayskullUserRequestPostProcessor.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The audit pipeline against real MongoDB and MySQL: the outbox repository, the atomicity of the outbox write with
 * the secret change, every field surviving the trip through MySQL and the API, the one-audit-per-secret rule of batch
 * reads, and the user type filters.
 */
class AuditPipelineIntegrationTest extends BaseIntegrationTest {

    private static final String ADMIN = "admin";

    @Autowired
    private AuditOutboxMongoRepository outboxRepository;
    @Autowired
    private AuditOutboxMapper outboxMapper;
    @Autowired
    private MongoTemplate mongoTemplate;
    @Autowired
    private AuditOutboxRelayer relayer;
    @Autowired
    private MysqlAuditStore store;
    @Autowired
    private OutboxWriteAuditRecorder recorder;
    @Autowired
    private SecretService secretService;
    @Autowired
    @Qualifier("transactionManager")
    private PlatformTransactionManager mongoTransactionManager;

    @AfterEach
    void clearRequestScope() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    private AuditOutboxEntity outboxEntry(String project, String status, Instant timestamp) {
        AuditOutboxEntity entry = outboxMapper.toPendingEntry(AuditEntry.builder().id(UUID.randomUUID().toString()).projectId(project)
                .resourceType("SECRET").resourceName("s").action("CREATE_SECRET").userId(ADMIN).timestamp(timestamp)
                .metadata(new HashMap<>()).build());
        entry.setSyncStatus(AuditSyncStatus.valueOf(status));
        return entry;
    }

    @Nested
    @DisplayName("AuditOutboxMongoRepositoryImpl against real MongoDB")
    class OutboxRepository {

        @Test
        void findPending_returnsOldestFirst_skipsExcludedIdsAndOtherStatuses() {
            String project = "outbox-find-" + UUID.randomUUID();
            Instant base = Instant.now().truncatedTo(ChronoUnit.MILLIS);
            AuditOutboxEntity newest = outboxEntry(project, "PENDING", base.plusSeconds(30));
            AuditOutboxEntity oldest = outboxEntry(project, "PENDING", base);
            AuditOutboxEntity middle = outboxEntry(project, "PENDING", base.plusSeconds(10));
            AuditOutboxEntity synced = outboxEntry(project, "SYNCED", base.minusSeconds(60));
            AuditOutboxEntity failed = outboxEntry(project, "FAILED", base.minusSeconds(50));
            outboxRepository.insert(List.of(newest, oldest, middle, synced, failed));

            List<String> all = ofProject(outboxRepository.findPending(1000, Set.of()), project);
            assertThat(all).containsExactly(oldest.getId(), middle.getId(), newest.getId());

            List<String> withoutOldest = ofProject(outboxRepository.findPending(1000, Set.of(oldest.getId())), project);
            assertThat(withoutOldest).containsExactly(middle.getId(), newest.getId());

            assertThat(outboxRepository.findPending(1, Set.of())).hasSize(1);
        }

        @Test
        void recordFailure_countsOnPendingEntriesOnly_andReturnsTheNewCount() {
            String project = "outbox-fail-" + UUID.randomUUID();
            AuditOutboxEntity pending = outboxEntry(project, "PENDING", Instant.now());
            AuditOutboxEntity parked = outboxEntry(project, "FAILED", Instant.now());
            outboxRepository.insert(List.of(pending, parked));

            assertThat(outboxRepository.recordFailure(pending.getId(), "first")).isEqualTo(1);
            assertThat(outboxRepository.recordFailure(pending.getId(), "second")).isEqualTo(2);
            // an operator-parked entry is not touched, and a missing one reports 0
            assertThat(outboxRepository.recordFailure(parked.getId(), "ignored")).isZero();
            assertThat(outboxRepository.recordFailure("no-such-id", "ignored")).isZero();

            AuditOutboxEntity stored = mongoTemplate.findById(pending.getId(), AuditOutboxEntity.class);
            assertThat(stored.getRetryCount()).isEqualTo(2);
            assertThat(stored.getLastError()).isEqualTo("second");
            assertThat(stored.getSyncStatus()).isEqualTo(AuditSyncStatus.PENDING);
            assertThat(mongoTemplate.findById(parked.getId(), AuditOutboxEntity.class).getRetryCount()).isZero();
        }

        @Test
        void markFailed_parksPendingEntriesOnly_andMarkSyncedNeverRevivesAFailedOne() {
            String project = "outbox-park-" + UUID.randomUUID();
            AuditOutboxEntity pending = outboxEntry(project, "PENDING", Instant.now());
            AuditOutboxEntity synced = outboxEntry(project, "SYNCED", Instant.now());
            outboxRepository.insert(List.of(pending, synced));

            outboxRepository.markFailed(pending.getId());
            outboxRepository.markFailed(synced.getId());

            assertThat(mongoTemplate.findById(pending.getId(), AuditOutboxEntity.class).getSyncStatus()).isEqualTo(AuditSyncStatus.FAILED);
            assertThat(mongoTemplate.findById(synced.getId(), AuditOutboxEntity.class).getSyncStatus()).isEqualTo(AuditSyncStatus.SYNCED);
            // a relayer that read the entry before it was parked must not flip it to SYNCED
            assertThat(outboxRepository.markSynced(List.of(pending.getId()), Instant.now())).isZero();
            assertThat(mongoTemplate.findById(pending.getId(), AuditOutboxEntity.class).getSyncStatus()).isEqualTo(AuditSyncStatus.FAILED);
        }

        @Test
        void deleteSyncedBefore_deletesOldSyncedEntriesOnly_inChunks() {
            String project = "outbox-purge-" + UUID.randomUUID();
            Instant cutoff = Instant.now().minus(Duration.ofDays(30));
            List<AuditOutboxEntity> entries = new ArrayList<>();
            for (int i = 0; i < 230; i++) { // more than two chunks of 100
                AuditOutboxEntity old = outboxEntry(project, "SYNCED", Instant.now());
                old.setSyncedAt(cutoff.minus(Duration.ofDays(1)));
                entries.add(old);
            }
            AuditOutboxEntity recent = outboxEntry(project, "SYNCED", Instant.now());
            recent.setSyncedAt(cutoff.plus(Duration.ofDays(1)));
            AuditOutboxEntity pendingOld = outboxEntry(project, "PENDING", Instant.now().minus(Duration.ofDays(90)));
            AuditOutboxEntity failedOld = outboxEntry(project, "FAILED", Instant.now().minus(Duration.ofDays(90)));
            failedOld.setSyncedAt(cutoff.minus(Duration.ofDays(5))); // even a stray syncedAt must not delete a FAILED entry
            entries.addAll(List.of(recent, pendingOld, failedOld));
            outboxRepository.insert(entries);

            assertThat(outboxRepository.deleteSyncedBefore(cutoff)).isGreaterThanOrEqualTo(230);

            List<AuditOutboxEntity> left = mongoTemplate.find(query(where("projectId").is(project)), AuditOutboxEntity.class);
            assertThat(left).extracting(AuditOutboxEntity::getId).containsExactlyInAnyOrder(recent.getId(), pendingOld.getId(), failedOld.getId());
        }

        private List<String> ofProject(List<AuditOutboxEntity> entries, String project) {
            return entries.stream().filter(e -> project.equals(e.getProjectId())).map(AuditOutboxEntity::getId).toList();
        }
    }

    @Nested
    @DisplayName("Outbox atomicity with the secret change")
    class Atomicity {

        @Test
        void rolledBackMongoTransaction_leavesNeitherTheSecretNorItsOutboxEntry() {
            String project = "atomic-rollback-" + UUID.randomUUID();
            signInForServiceCalls();

            assertThatThrownBy(() -> new TransactionTemplate(mongoTransactionManager).executeWithoutResult(status -> {
                secretService.createSecret(project, createRequest("atomic-secret")); // the aspect queues its audit here
                throw new IllegalStateException("fails after the audit was queued");
            })).isInstanceOf(IllegalStateException.class);

            assertThat(mongoTemplate.find(query(where("projectId").is(project)), AuditOutboxEntity.class)).isEmpty();
            assertThat(secretsOf(project)).isZero();
        }

        @Test
        void committedMongoTransaction_keepsTheSecretAndExactlyOneOutboxEntry() {
            String project = "atomic-commit-" + UUID.randomUUID();
            signInForServiceCalls();

            new TransactionTemplate(mongoTransactionManager).executeWithoutResult(status ->
                    secretService.createSecret(project, createRequest("atomic-secret")));

            assertThat(mongoTemplate.find(query(where("projectId").is(project)), AuditOutboxEntity.class))
                    .singleElement().satisfies(e -> assertThat(e.getAction()).isEqualTo("CREATE_SECRET"));
            assertThat(secretsOf(project)).isEqualTo(1);
        }

        @Test
        void recordingOutsideAnyTransaction_isRefused() {
            AuditEntry entry = AuditEntry.builder().id(UUID.randomUUID().toString()).projectId("p").build();

            assertThatThrownBy(() -> recorder.record(entry)).isInstanceOf(IllegalStateException.class);
        }

        private void signInForServiceCalls() {
            SecurityContextHolder.getContext().setAuthentication(new GrayskullAuthentication(ADMIN, null));
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        }

        private CreateSecretRequest createRequest(String name) {
            CreateSecretRequest request = new CreateSecretRequest();
            request.setName(name);
            request.setProvider("SELF");
            request.setData(new SecretDataPayload("public", "private"));
            return request;
        }

        private long secretsOf(String project) {
            return mongoTemplate.count(query(where("projectId").is(project)), "secret");
        }
    }

    @Nested
    @DisplayName("Fields and filters through MySQL and the API")
    class ReadBack {

        @Test
        void everyField_roundTripsThroughMysqlAndTheApi() throws Exception {
            String project = "roundtrip-" + UUID.randomUUID();
            // the write path goes through the MongoDB outbox, which keeps milliseconds
            Instant timestamp = Instant.now().minus(Duration.ofDays(3)).truncatedTo(ChronoUnit.MILLIS);
            AuditEntry entry = AuditEntry.builder().id(UUID.randomUUID().toString()).projectId(project).resourceType("SECRET")
                    .resourceName("round-trip").resourceVersion(7).action("UPGRADE_SECRET_DATA").userId("human:jane").actorId("actor-1")
                    .ips(new HashMap<>(Map.of("Remote-Conn-Addr", "10.0.0.1", "X-Forwarded-For", "1.2.3.4")))
                    .metadata(new HashMap<>(Map.of("publicPart", "pub", "note", "ünïcode ✓", "empty", "")))
                    .timestamp(timestamp).build();
            outboxRepository.insert(outboxMapper.toPendingEntry(entry));

            relayer.tick();

            String body = mockMvc.perform(get("/v1/audit/projects/{projectId}", project).with(user(ADMIN)))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat((Integer) JsonPath.read(body, "$.data.total")).isEqualTo(1);
            assertThat((String) JsonPath.read(body, "$.data.entries[0].id")).isEqualTo(entry.getId());
            assertThat((String) JsonPath.read(body, "$.data.entries[0].resourceName")).isEqualTo("round-trip");
            assertThat((Integer) JsonPath.read(body, "$.data.entries[0].resourceVersion")).isEqualTo(7);
            assertThat((String) JsonPath.read(body, "$.data.entries[0].action")).isEqualTo("UPGRADE_SECRET_DATA");
            assertThat((String) JsonPath.read(body, "$.data.entries[0].userId")).isEqualTo("human:jane");
            assertThat((String) JsonPath.read(body, "$.data.entries[0].actorId")).isEqualTo("actor-1");
            assertThat(Instant.parse(JsonPath.read(body, "$.data.entries[0].timestamp"))).isEqualTo(timestamp);
            Map<String, String> ips = JsonPath.read(body, "$.data.entries[0].ips");
            assertThat(ips).containsEntry("Remote-Conn-Addr", "10.0.0.1").containsEntry("X-Forwarded-For", "1.2.3.4");
            Map<String, String> metadata = JsonPath.read(body, "$.data.entries[0].metadata");
            assertThat(metadata).containsEntry("publicPart", "pub").containsEntry("note", "ünïcode ✓").containsEntry("empty", "");
        }

        @Test
        void userTypeFilters_serviceHumanAndOther_areDisjoint() throws Exception {
            String project = "usertype-" + UUID.randomUUID();
            Instant base = Instant.now().minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.SECONDS);
            Map<String, String> userByAudit = new LinkedHashMap<>();
            String[] users = {"service:job", "human:jane", "plain-user", null};
            List<AuditEntry> entries = new ArrayList<>();
            for (int i = 0; i < users.length; i++) {
                AuditEntry e = AuditEntry.builder().id(UUID.randomUUID().toString()).projectId(project).resourceType("SECRET")
                        .resourceName("s" + i).action("READ_SECRET").userId(users[i]).timestamp(base.plusSeconds(i)).build();
                entries.add(e);
                userByAudit.put(e.getId(), users[i]);
            }
            store.insertMissing(entries);

            assertThat(idsOf(project, "SERVICE")).containsExactly(entries.get(0).getId());
            assertThat(idsOf(project, "HUMAN")).containsExactly(entries.get(1).getId());
            // neither prefix: a plain user and an anonymous one; excluded from both filters above
            assertThat(idsOf(project, "OTHER")).containsExactlyInAnyOrder(entries.get(2).getId(), entries.get(3).getId());
            assertThat(idsOf(project, null)).hasSize(4);
        }

        @Test
        void unknownUserType_isABadRequest() throws Exception {
            mockMvc.perform(get("/v1/audit").with(user(ADMIN)).param("userType", "ROBOT"))
                    .andExpect(status().isBadRequest());
        }

        private List<String> idsOf(String project, String userType) throws Exception {
            var request = get("/v1/audit/projects/{projectId}", project).with(user(ADMIN)).param("limit", "50");
            if (userType != null) {
                request.param("userType", userType);
            }
            String body = mockMvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            return JsonPath.read(body, "$.data.entries[*].id");
        }
    }

    @Nested
    @DisplayName("One audit per secret in a request")
    class OneAuditPerSecret {

        @Test
        void batchRead_ofThreeSecrets_storesThreeDistinctAudits_andARepeatedSendAddsNone() throws Exception {
            String project = "batch-audits-" + UUID.randomUUID();
            for (String name : List.of("a", "b", "c")) {
                performCreateSecret(project, name, "v", ADMIN).andExpect(status().isOk());
            }
            String batch = "{\"secrets\":[" + String.join(",", List.of("a", "b", "c").stream()
                    .map(n -> "{\"projectId\":\"" + project + "\",\"secretName\":\"" + n + "\",\"lastKnownVersion\":0}").toList()) + "]}";

            mockMvc.perform(post("/v1/secrets/batch").with(user(ADMIN)).contentType(MediaType.APPLICATION_JSON).content(batch))
                    .andExpect(status().isOk());

            // read audits are saved asynchronously
            await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(batchAuditIds(project)).hasSize(3));
            List<String> ids = batchAuditIds(project);
            assertThat(new HashSet<>(ids)).hasSize(3);

            // the same audits arriving again (a retry) are skipped as duplicates, not stored twice
            List<AuditEntry> again = new ArrayList<>();
            for (String id : ids) {
                again.add(AuditEntry.builder().id(id).projectId(project).resourceType("SECRET").resourceName("x").action("BATCH_GET_SECRETS").build());
            }
            assertThat(store.insertMissing(again)).isZero();
            assertThat(batchAuditIds(project)).hasSize(3);
        }

        private List<String> batchAuditIds(String project) throws Exception {
            String body = mockMvc.perform(get("/v1/audit/projects/{projectId}", project).with(user(ADMIN))
                            .param("action", "BATCH_GET_SECRETS").param("limit", "50"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            return JsonPath.read(body, "$.data.entries[*].id");
        }
    }
}
