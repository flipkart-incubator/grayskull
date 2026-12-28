package com.flipkart.grayskull.spimpl.repositories;

import com.flipkart.grayskull.spi.models.Sighting;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexOperations;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SightingRepositoryImplTest {

    private static Sighting.SightingBuilder sighting(String consumption, Integer applied) {
        return Sighting.builder().id("sec-1|7|c/n/Deployment/app").secretRef("sec-1").version(7)
                .workload(new Sighting.Workload("c", "n", "Deployment", "app"))
                .consumption(consumption).refreshHookAppliedVersion(applied)
                .firstSeen(Instant.parse("2026-12-01T08:00:00Z")).lastSeen(Instant.parse("2026-12-08T11:00:00Z"));
    }

    private static Document update(Sighting sighting) {
        return SightingRepositoryImpl.sightingUpdate(sighting).getUpdateObject();
    }

    @Test
    void firstSeenTakesTheEarliestAndLastSeenTheLatest() {
        Document update = update(sighting(Sighting.SDK_NO_HOOK, null).build());
        assertThat(update.get("$min", Document.class)).containsKey("first_seen");
        assertThat(update.get("$max", Document.class)).containsKey("last_seen").doesNotContainKey("refresh_hook_applied_version");
    }

    @Test
    void newEntriesStartUnvalidated() {
        Document onInsert = update(sighting(Sighting.SDK_NO_HOOK, null).build()).get("$setOnInsert", Document.class);
        assertThat(onInsert).containsEntry("validated", false).containsEntry("secret_ref", "sec-1")
                .containsEntry("version", 7).containsKey("workload").containsEntry("consumption", Sighting.SDK_NO_HOOK);
    }

    @Test
    void aHeartbeatWithAHookSetsConsumptionAndAppliedVersion() {
        Document update = update(sighting(Sighting.SDK_HOOK, 7).build());
        assertThat(update.get("$set", Document.class)).containsEntry("consumption", Sighting.SDK_HOOK);
        assertThat(update.get("$max", Document.class)).containsEntry("refresh_hook_applied_version", 7);
        assertThat(update.get("$setOnInsert", Document.class)).doesNotContainKey("consumption");
    }

    @Test
    void upsertingNothingTouchesNoMongo() {
        MongoTemplate template = mock(MongoTemplate.class);
        new SightingRepositoryImpl(template).upsertSightings(List.of());
        verifyNoInteractions(template);
    }

    @Test
    void upsertsEverySightingInOneBulkAndCreatesIndexesOnce() {
        MongoTemplate template = mock(MongoTemplate.class);
        BulkOperations bulk = mock(BulkOperations.class);
        when(template.bulkOps(BulkOperations.BulkMode.UNORDERED, "sightings")).thenReturn(bulk);
        when(template.indexOps("sightings")).thenReturn(mock(IndexOperations.class));
        SightingRepositoryImpl repository = new SightingRepositoryImpl(template);
        Sighting podWithGaps = sighting(Sighting.SDK_NO_HOOK, null).workload(new Sighting.Workload("c", null, null, "app")).build();

        repository.upsertSightings(List.of(sighting(Sighting.VM, null).build(), podWithGaps));
        repository.upsertSightings(List.of(podWithGaps));

        verify(bulk, times(3)).upsert(any(org.springframework.data.mongodb.core.query.Query.class), any(org.springframework.data.mongodb.core.query.Update.class));
        verify(bulk, times(2)).execute();
        verify(template, times(2)).indexOps("sightings");
    }
}
