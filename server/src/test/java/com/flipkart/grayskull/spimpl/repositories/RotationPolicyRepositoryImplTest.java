package com.flipkart.grayskull.spimpl.repositories;

import com.flipkart.grayskull.entities.RotationPolicyEntity;
import com.flipkart.grayskull.mappers.RotationPolicyMapperImpl;
import com.flipkart.grayskull.spi.models.rotation.RotationPolicy;
import com.mongodb.client.result.DeleteResult;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RotationPolicyRepositoryImplTest {

    private final MongoTemplate mongoTemplate = mock(MongoTemplate.class);
    private final RotationPolicyRepositoryImpl repository = new RotationPolicyRepositoryImpl(mongoTemplate, new RotationPolicyMapperImpl());

    @Test
    void insert_sortsMetadataAndKeepsNullMetadata() {
        when(mongoTemplate.insert(any(RotationPolicyEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        RotationPolicy saved = repository.insert(RotationPolicy.builder().policyId("p").metadata(Map.of("b", "2", "a", "1")).build());
        assertInstanceOf(TreeMap.class, saved.getMetadata());
        assertEquals(List.of("a", "b"), List.copyOf(saved.getMetadata().keySet()));

        assertNull(repository.insert(RotationPolicy.builder().policyId("q").build()).getMetadata());
    }

    @Test
    void find_withoutFilters_queriesEverything() {
        when(mongoTemplate.find(any(Query.class), eq(RotationPolicyEntity.class))).thenReturn(List.of());

        assertEquals(List.of(), repository.find(null, null, null, null, null, null));

        ArgumentCaptor<Query> query = ArgumentCaptor.forClass(Query.class);
        verify(mongoTemplate).find(query.capture(), eq(RotationPolicyEntity.class));
        assertTrue(query.getValue().getQueryObject().isEmpty());
    }

    @Test
    void findPage_skipsLimitsAndSorts_andCountUsesTheSameFilters() {
        when(mongoTemplate.find(any(Query.class), eq(RotationPolicyEntity.class))).thenReturn(List.of());
        when(mongoTemplate.count(any(Query.class), eq(RotationPolicyEntity.class))).thenReturn(7L);

        assertEquals(List.of(), repository.find(null, "T", null, "p", null, null, 20, 10));
        assertEquals(7L, repository.count(null, "T", null, "p", null, null));

        ArgumentCaptor<Query> page = ArgumentCaptor.forClass(Query.class);
        verify(mongoTemplate).find(page.capture(), eq(RotationPolicyEntity.class));
        assertEquals(20L, page.getValue().getSkip());
        assertEquals(10, page.getValue().getLimit());
        assertFalse(page.getValue().getSortObject().isEmpty());

        ArgumentCaptor<Query> count = ArgumentCaptor.forClass(Query.class);
        verify(mongoTemplate).count(count.capture(), eq(RotationPolicyEntity.class));
        assertEquals(page.getValue().getQueryObject(), count.getValue().getQueryObject());
    }

    @Test
    void replace_whenVersionMoved_failsOptimistically() {
        when(mongoTemplate.findAndReplace(any(Query.class), any(RotationPolicyEntity.class))).thenReturn(null);

        RotationPolicy policy = RotationPolicy.builder().policyId("p").version(2L).build();
        assertThrows(OptimisticLockingFailureException.class, () -> repository.replace(policy, 1L));
    }

    @Test
    void deleteDisabled_whenNothingRemoved_failsOptimistically() {
        when(mongoTemplate.remove(any(Query.class), eq(RotationPolicyEntity.class))).thenReturn(DeleteResult.acknowledged(0));
        assertThrows(OptimisticLockingFailureException.class, () -> repository.deleteDisabled("p", 1L));

        when(mongoTemplate.remove(any(Query.class), eq(RotationPolicyEntity.class))).thenReturn(DeleteResult.acknowledged(1));
        assertDoesNotThrow(() -> repository.deleteDisabled("p", 1L));
    }
}
