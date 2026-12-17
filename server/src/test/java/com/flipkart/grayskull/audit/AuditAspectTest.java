package com.flipkart.grayskull.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.flipkart.grayskull.audit.utils.RequestUtils;
import com.flipkart.grayskull.entities.AuditEntryEntity;
import com.flipkart.grayskull.models.dto.response.RollbackSecretResponse;
import com.flipkart.grayskull.models.dto.response.UpdateProviderMetaResponse;
import com.flipkart.grayskull.spi.authn.GrayskullAuthentication;
import com.flipkart.grayskull.spi.repositories.AuditEntryRepository;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@DisplayName("AuditAspect Unit Tests")
class AuditAspectTest {

    private AuditEntryRepository auditEntryRepository;
    private RequestUtils requestUtils;
    private AuditAspect auditAspect;
    private SecurityContext securityContext;

    @BeforeEach
    void setUp() {
        auditEntryRepository = mock(AuditEntryRepository.class);
        requestUtils = mock(RequestUtils.class);
        auditAspect = new AuditAspect(auditEntryRepository, requestUtils);

        securityContext = mock(SecurityContext.class);
        SecurityContextHolder.setContext(securityContext);
    }

    @Audit(action = AuditAction.READ_SECRET)
    public void dummyMethod(String projectId) {
    }

    @Audit(action = AuditAction.ROLLBACK_SECRET_DATA)
    public void rollbackMethod() {
    }

    @Audit(action = AuditAction.UPDATE_METADATA)
    public void updateMetadataMethod() {
    }

    private AuditEntryEntity auditWith(String methodName, Object result) throws NoSuchMethodException {
        JoinPoint joinPoint = mock(JoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        when(joinPoint.getSignature()).thenReturn(signature);
        // only the @Audit annotation is read from the method; argument names and values come from the mocks
        when(signature.getMethod()).thenReturn(this.getClass().getMethod(methodName));
        when(signature.getParameterNames()).thenReturn(new String[]{"projectId", "secretName"});
        when(joinPoint.getArgs()).thenReturn(new Object[]{"project123", "db-pass"});
        when(requestUtils.getAdditionalMetadata()).thenReturn(new HashMap<>());
        when(requestUtils.getRemoteIPs()).thenReturn(new HashMap<>());
        when(securityContext.getAuthentication()).thenReturn(null);

        auditAspect.auditSuccess(joinPoint, result);

        ArgumentCaptor<AuditEntryEntity> captor = ArgumentCaptor.forClass(AuditEntryEntity.class);
        verify(auditEntryRepository).save(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("rollback audit records target version, name and from/to metadata")
    void auditSuccess_rollback_recordsVersionsAndName() throws NoSuchMethodException {
        AuditEntryEntity entry = auditWith("rollbackMethod", new RollbackSecretResponse("db-pass", 3, 2));

        assertThat(entry.getAction()).isEqualTo(AuditAction.ROLLBACK_SECRET_DATA.name());
        assertThat(entry.getResourceName()).isEqualTo("db-pass");
        assertThat(entry.getResourceVersion()).isEqualTo(2);
        assertThat(entry.getMetadata()).containsEntry("from", "3").containsEntry("to", "2");
    }

    @Test
    @DisplayName("rollback audit falls back to the argument name and no version without a rollback result")
    void auditSuccess_rollback_withoutResult() throws NoSuchMethodException {
        AuditEntryEntity entry = auditWith("rollbackMethod", null);

        assertThat(entry.getResourceName()).isEqualTo("db-pass");
        assertThat(entry.getResourceVersion()).isNull();
        assertThat(entry.getMetadata()).doesNotContainKeys("from", "to");
    }

    @Test
    @DisplayName("provider-meta update audit records the new metadata version")
    void auditSuccess_updateMetadata_recordsMetadataVersion() throws NoSuchMethodException {
        AuditEntryEntity entry = auditWith("updateMetadataMethod",
                new UpdateProviderMetaResponse(Map.of("k", "v"), 3, null, "admin"));

        assertThat(entry.getAction()).isEqualTo(AuditAction.UPDATE_METADATA.name());
        assertThat(entry.getResourceName()).isEqualTo("db-pass");
        assertThat(entry.getResourceVersion()).isEqualTo(3);
    }

    @Test
    @DisplayName("provider-meta update audit has no version without an update result")
    void auditSuccess_updateMetadata_withoutResult() throws NoSuchMethodException {
        assertThat(auditWith("updateMetadataMethod", null).getResourceVersion()).isNull();
    }

    @Test
    @DisplayName("auditSuccess should save AuditEntryEntity with additional metadata")
    void auditSuccess_shouldSaveAuditEntry_withAdditionalMetadata() throws NoSuchMethodException {
        // Setup JoinPoint
        JoinPoint joinPoint = mock(JoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        when(joinPoint.getSignature()).thenReturn(signature);
        Method dummyMethod = this.getClass().getMethod("dummyMethod", String.class);
        when(signature.getMethod()).thenReturn(dummyMethod);
        when(signature.getParameterNames()).thenReturn(new String[]{"projectId"});
        when(joinPoint.getArgs()).thenReturn(new Object[]{"project123"});

        // Setup RequestUtils
        Map<String, String> additionalMetadata = new HashMap<>();
        additionalMetadata.put("customKey", "customValue");
        when(requestUtils.getAdditionalMetadata()).thenReturn(additionalMetadata);
        Map<String, String> ips = new HashMap<>();
        ips.put("Remote-Conn-Addr", "127.0.0.1");
        when(requestUtils.getRemoteIPs()).thenReturn(ips);

        // Setup Security Context
        GrayskullAuthentication authentication = mock(GrayskullAuthentication.class);
        when(securityContext.getAuthentication()).thenReturn(authentication);
        when(authentication.getName()).thenReturn("user1");
        when(authentication.getActor()).thenReturn("actor1");

        // Execute
        auditAspect.auditSuccess(joinPoint, null);

        // Verify
        ArgumentCaptor<AuditEntryEntity> captor = ArgumentCaptor.forClass(AuditEntryEntity.class);
        verify(auditEntryRepository).save(captor.capture());

        AuditEntryEntity savedEntity = captor.getValue();
        assertThat(savedEntity.getProjectId()).isEqualTo("project123");
        assertThat(savedEntity.getAction()).isEqualTo(AuditAction.READ_SECRET.name());
        assertThat(savedEntity.getUserId()).isEqualTo("user1");
        assertThat(savedEntity.getActorId()).isEqualTo("actor1");
        assertThat(savedEntity.getIps()).containsEntry("Remote-Conn-Addr", "127.0.0.1");
    }

    @Test
    @DisplayName("auditSuccess should save AuditEntryEntity with default user and null actor when context is empty")
    void auditSuccess_shouldSaveWithDefaultUser() throws NoSuchMethodException {
        // Setup JoinPoint
        JoinPoint joinPoint = mock(JoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        when(joinPoint.getSignature()).thenReturn(signature);
        Method dummyMethod = this.getClass().getMethod("dummyMethod", String.class);
        when(signature.getMethod()).thenReturn(dummyMethod);
        when(signature.getParameterNames()).thenReturn(new String[]{"projectId"});
        when(joinPoint.getArgs()).thenReturn(new Object[]{"project123"});

        // Setup RequestUtils
        when(requestUtils.getAdditionalMetadata()).thenReturn(new HashMap<>());
        Map<String, String> ips = new HashMap<>();
        ips.put("Remote-Conn-Addr", "127.0.0.1");
        when(requestUtils.getRemoteIPs()).thenReturn(ips);

        // Empty Security Context
        when(securityContext.getAuthentication()).thenReturn(null);

        // Execute
        auditAspect.auditSuccess(joinPoint, null);

        // Verify
        ArgumentCaptor<AuditEntryEntity> captor = ArgumentCaptor.forClass(AuditEntryEntity.class);
        verify(auditEntryRepository).save(captor.capture());

        AuditEntryEntity savedEntity = captor.getValue();
        assertThat(savedEntity.getUserId()).isEqualTo("system");
        assertThat(savedEntity.getActorId()).isNull();
    }
}
