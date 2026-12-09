package com.flipkart.grayskull.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flipkart.grayskull.audit.utils.RequestUtils;
import com.flipkart.grayskull.mappers.RotationPolicyMapperImpl;
import com.flipkart.grayskull.spi.models.AuditEntry;
import com.flipkart.grayskull.spi.models.enums.PolicyScope;
import com.flipkart.grayskull.spi.models.enums.PolicyState;
import com.flipkart.grayskull.spi.models.rotation.RotationPolicy;
import com.flipkart.grayskull.spi.repositories.AuditEntryRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RotationPolicyAuditorTest {

    private final AuditEntryRepository repository = mock(AuditEntryRepository.class);
    private final RequestUtils requestUtils = mock(RequestUtils.class);

    @Test
    void outsideARequest_auditsAsSystemWithoutIps() {
        SecurityContextHolder.clearContext();
        RotationPolicyAuditor auditor = new RotationPolicyAuditor(repository, requestUtils, new RotationPolicyMapperImpl(),
                new ObjectMapper().findAndRegisterModules());
        RotationPolicy before = policy(Map.of(), 1L);
        RotationPolicy after = policy(Map.of(), 2L);
        after.setState(PolicyState.DISABLED);

        auditor.updated(before, after);

        ArgumentCaptor<AuditEntry> entry = ArgumentCaptor.forClass(AuditEntry.class);
        verify(repository).save(entry.capture());
        assertEquals(AuditConstants.DEFAULT_USER, entry.getValue().getUserId());
        assertNull(entry.getValue().getActorId());
        assertNull(entry.getValue().getIps());
        assertNull(entry.getValue().getProjectId());
        assertTrue(entry.getValue().getMetadata().get("new").contains("\"state\":\"DISABLED\""));
        verifyNoInteractions(requestUtils);
    }

    @Test
    void serializationFailure_failsTheChange() throws JsonProcessingException {
        ObjectMapper objectMapper = mock(ObjectMapper.class);
        when(objectMapper.writeValueAsString(any())).thenThrow(new JsonProcessingException("boom") { });
        RotationPolicyAuditor auditor = new RotationPolicyAuditor(repository, requestUtils, new RotationPolicyMapperImpl(), objectMapper);

        assertThrows(IllegalArgumentException.class, () -> auditor.destroyed(policy(Map.of("environment", "PROD"), 3L)));
        verifyNoInteractions(repository);
    }

    private static RotationPolicy policy(Map<String, String> metadata, long version) {
        return RotationPolicy.builder().policyId("pol_1").version(version).scope(PolicyScope.GLOBAL)
                .secretType("T").metadata(metadata).state(PolicyState.ACTIVE).build();
    }
}
