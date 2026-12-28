package com.flipkart.grayskull.authz;

import com.flipkart.grayskull.models.dto.request.HeldSecret;
import com.flipkart.grayskull.models.dto.request.SecretVersionEntry;
import com.flipkart.grayskull.spi.GrayskullAuthorizationProvider;
import com.flipkart.grayskull.spi.authn.GrayskullAuthentication;
import com.flipkart.grayskull.spi.authz.AuthorizationContext;
import com.flipkart.grayskull.spi.models.Project;
import com.flipkart.grayskull.spi.models.Secret;
import com.flipkart.grayskull.spi.models.SecretProvider;
import com.flipkart.grayskull.spi.repositories.ProjectRepository;
import com.flipkart.grayskull.spi.repositories.SecretProviderRepository;
import com.flipkart.grayskull.spi.repositories.SecretRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;

import static com.flipkart.grayskull.service.utils.SecretProviderConstants.PROVIDER_SELF;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class GrayskullSecurityTest {

    private final ProjectRepository projectRepository = mock();
    private final SecretRepository secretRepository = mock();
    private final SecretProviderRepository secretProviderRepository = mock();
    private final GrayskullAuthorizationProvider authorizationProvider = mock();
    private final GrayskullSecurity grayskullSecurity = new GrayskullSecurity(projectRepository, secretRepository, secretProviderRepository, authorizationProvider);

    private final Authentication authentication = new GrayskullAuthentication("test-user", null);
    private final Project project = Project.builder()
            .id("test-project")
            .kmsKeyId("test-key")
            .build();
    private final Secret secret = Secret.builder()
            .name("test-secret")
            .projectId("test-project")
            .build();

    @BeforeEach
    void setUp() {
        // other test classes may leave a (mocked) SecurityContext on this thread
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void hasPermission_ProjectLevel_WhenAuthorized_ReturnsTrue() {
        // Given
        SecurityContextHolder.getContext().setAuthentication(authentication);
        when(projectRepository.findByIdOrTransient("test-project")).thenReturn(project);
        when(authorizationProvider.isAuthorized(any(AuthorizationContext.class), eq("secrets.list"))).thenReturn(true);

        // When
        boolean result = grayskullSecurity.hasPermission("test-project", "secrets.list");

        // Then
        assertTrue(result);
    }

    @Test
    void hasPermission_ProjectLevel_WhenNotAuthorized_ReturnsFalse() {
        // Given
        SecurityContextHolder.getContext().setAuthentication(authentication);
        when(projectRepository.findByIdOrTransient("test-project")).thenReturn(project);
        when(authorizationProvider.isAuthorized(any(AuthorizationContext.class), eq("secrets.list"))).thenReturn(false);

        // When
        boolean result = grayskullSecurity.hasPermission("test-project", "secrets.list");

        // Then
        assertFalse(result);
    }

    @Test
    void hasPermission_SecretLevel_WhenProjectAndSecretExist_AndAuthorized_ReturnsTrue() {
        // Given
        SecurityContextHolder.getContext().setAuthentication(authentication);
        when(projectRepository.findById("test-project")).thenReturn(Optional.of(project));
        when(secretRepository.findByProjectIdAndName("test-project", "test-secret")).thenReturn(Optional.of(secret));
        when(authorizationProvider.isAuthorized(any(AuthorizationContext.class), eq("secret.read.value"))).thenReturn(true);

        // When
        boolean result = grayskullSecurity.hasPermission("test-project", "test-secret", "secret.read.value");

        // Then
        assertTrue(result);
    }

    @Test
    void hasPermission_SecretLevel_WhenProjectAndSecretExist_AndNotAuthorized_ReturnsFalse() {
        // Given
        SecurityContextHolder.getContext().setAuthentication(authentication);
        when(projectRepository.findById("test-project")).thenReturn(Optional.of(project));
        when(secretRepository.findByProjectIdAndName("test-project", "test-secret")).thenReturn(Optional.of(secret));
        when(authorizationProvider.isAuthorized(any(AuthorizationContext.class), eq("secret.read.value"))).thenReturn(false);

        // When
        boolean result = grayskullSecurity.hasPermission("test-project", "test-secret", "secret.read.value");

        // Then
        assertFalse(result);
    }

    @Test
    void hasPermission_SecretLevel_WhenProjectExistsButSecretDoesNot_FallsBackToProjectLevel() {
        // Given
        SecurityContextHolder.getContext().setAuthentication(authentication);
        when(projectRepository.findById("test-project")).thenReturn(Optional.of(project));
        when(secretRepository.findByProjectIdAndName("test-project", "non-existent-secret")).thenReturn(Optional.empty());
        when(authorizationProvider.isAuthorized(any(AuthorizationContext.class), eq("secret.create"))).thenReturn(true);

        // When
        boolean result = grayskullSecurity.hasPermission("test-project", "non-existent-secret", "secret.create");

        // Then
        assertTrue(result);
    }

    @Test
    void hasPermission_SecretLevel_WhenProjectDoesNotExist_ReturnsFalse() {
        // Given
        SecurityContextHolder.getContext().setAuthentication(authentication);
        when(projectRepository.findById("non-existent-project")).thenReturn(Optional.empty());

        // When
        boolean result = grayskullSecurity.hasPermission("non-existent-project", "test-secret", "secret.read.value");

        // Then
        assertFalse(result);
    }

    @Test
    void hasPermission_GlobalLevel_WhenAuthorized_ReturnsTrue() {
        // Given
        SecurityContextHolder.getContext().setAuthentication(authentication);
        when(authorizationProvider.isAuthorized(any(GrayskullAuthentication.class), eq("providers.create"))).thenReturn(true);

        // When
        boolean result = grayskullSecurity.hasPermission("providers.create");

        // Then
        assertTrue(result);
    }

    @Test
    void hasPermission_GlobalLevel_WhenNotAuthorized_ReturnsFalse() {
        // Given
        SecurityContextHolder.getContext().setAuthentication(authentication);
        when(authorizationProvider.isAuthorized(any(GrayskullAuthentication.class), eq("providers.create"))).thenReturn(false);

        // When
        boolean result = grayskullSecurity.hasPermission("providers.create");

        // Then
        assertFalse(result);
    }

    // Tests for checkProviderAuthorization method
    @Test
    void checkProviderAuthorization_WhenProviderIsSelfAndUserHasNoActor_ReturnsTrue() {
        // Given - User with no actor name
        Authentication authWithoutActor = new GrayskullAuthentication("test-user", null);
        SecurityContextHolder.getContext().setAuthentication(authWithoutActor);

        // When & Then
        assertTrue(grayskullSecurity.checkProviderAuthorization(PROVIDER_SELF));
    }

    @Test
    void checkProviderAuthorization_WhenProviderIsSelfAndUserHasActor_ReturnsTrue() {
        // Given - User with actor name
        Authentication authWithActor = new GrayskullAuthentication("test-user", "actor-name");
        SecurityContextHolder.getContext().setAuthentication(authWithActor);

        // When & Then
        assertTrue(grayskullSecurity.checkProviderAuthorization(PROVIDER_SELF));
    }

    @Test
    void checkProviderAuthorization_WhenProviderIsNotSelfAndUserHasNoActor_ThrowsAccessDeniedException() {
        // Given - User with no actor name
        Authentication authWithoutActor = new GrayskullAuthentication("test-user", null);
        SecurityContextHolder.getContext().setAuthentication(authWithoutActor);

        // When & Then
        AccessDeniedException exception = assertThrows(AccessDeniedException.class, 
            () -> grayskullSecurity.checkProviderAuthorization("test-provider"));
        assertEquals("Expected an actor name for the test-provider managed secrets", exception.getMessage());
    }

    @Test
    void checkProviderAuthorization_WhenProviderNotFound_ReturnsFalse() {
        // Given - User with actor name but provider doesn't exist
        Authentication authWithActor = new GrayskullAuthentication("test-user", "actor-name");
        SecurityContextHolder.getContext().setAuthentication(authWithActor);
        when(secretProviderRepository.findByName("non-existent-provider")).thenReturn(Optional.empty());

        // When & Then
        assertFalse(grayskullSecurity.checkProviderAuthorization("non-existent-provider"));
    }

    @Test
    void checkProviderAuthorization_WhenActorNameMatchesProviderPrincipal_ReturnsTrue() {
        // Given - User with actor name that matches provider principal
        String actorName = "matching-actor";
        Authentication authWithActor = new GrayskullAuthentication("test-user", actorName);
        SecurityContextHolder.getContext().setAuthentication(authWithActor);
        
        SecretProvider provider = SecretProvider.builder()
                .name("test-provider")
                .principal(actorName)
                .build();
        when(secretProviderRepository.findByName("test-provider")).thenReturn(Optional.of(provider));

        // When & Then
        assertTrue(grayskullSecurity.checkProviderAuthorization("test-provider"));
    }

    @Test
    void checkProviderAuthorization_WhenActorNameDoesNotMatchProviderPrincipal_ReturnsFalse() {
        // Given - User with actor name that doesn't match provider principal
        Authentication authWithActor = new GrayskullAuthentication("test-user", "wrong-actor");
        SecurityContextHolder.getContext().setAuthentication(authWithActor);
        
        SecretProvider provider = SecretProvider.builder()
                .name("test-provider")
                .principal("correct-actor")
                .build();
        when(secretProviderRepository.findByName("test-provider")).thenReturn(Optional.of(provider));

        // When & Then
        assertFalse(grayskullSecurity.checkProviderAuthorization("test-provider"));
    }

    // Tests for hasPermissionForSecrets method (batch authz).
    // Contract: no DB fetches; for each entry, transient Project/Secret are built from the
    // request and the SPI is called via bulkAuthorize.
    @Test
    void hasPermissionForSecrets_WhenAllAuthorized_ReturnsTrue_AndMakesNoDbCalls() {
        SecurityContextHolder.getContext().setAuthentication(authentication);
        when(authorizationProvider.bulkAuthorize(any(), eq("secrets.read.value")))
                .thenReturn(true);

        List<SecretVersionEntry> entries = List.of(
                new SecretVersionEntry("proj-a", "secret-1", 1),
                new SecretVersionEntry("proj-b", "secret-2", 2));

        assertTrue(grayskullSecurity.hasPermissionForSecrets(entries, "secrets.read.value"));

        verifyNoInteractions(projectRepository);
        verifyNoInteractions(secretRepository);
        verify(authorizationProvider, times(1))
                .bulkAuthorize(any(), eq("secrets.read.value"));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void hasPermissionForSecrets_PassesAllEntriesToBulkApi() {
        SecurityContextHolder.getContext().setAuthentication(authentication);
        ArgumentCaptor<List<AuthorizationContext>> captor = ArgumentCaptor.forClass((Class) List.class);
        when(authorizationProvider.bulkAuthorize(captor.capture(), eq("secrets.read.value"))).thenReturn(true);

        List<SecretVersionEntry> entries = List.of(
                new SecretVersionEntry("proj-a", "secret-1", 1),
                new SecretVersionEntry("proj-b", "secret-2", 2));

        assertTrue(grayskullSecurity.hasPermissionForSecrets(entries, "secrets.read.value"));

        List<AuthorizationContext> forwarded = captor.getValue();
        assertEquals(2, forwarded.size());
        assertEquals("proj-a", forwarded.get(0).getProjectId());
        assertEquals(Optional.of("secret-1"), forwarded.get(0).getSecretName());
        assertEquals("proj-b", forwarded.get(1).getProjectId());
        assertEquals(Optional.of("secret-2"), forwarded.get(1).getSecretName());
    }

    @Test
    void hasPermissionForSecrets_WhenBulkDenies_ReturnsFalse() {
        SecurityContextHolder.getContext().setAuthentication(authentication);
        when(authorizationProvider.bulkAuthorize(any(), eq("secrets.read.value")))
                .thenReturn(false);

        List<SecretVersionEntry> entries = List.of(
                new SecretVersionEntry("proj-a", "s1", 1),
                new SecretVersionEntry("proj-a", "s2", 2));

        assertFalse(grayskullSecurity.hasPermissionForSecrets(entries, "secrets.read.value"));
        verify(authorizationProvider, times(1))
                .bulkAuthorize(any(), eq("secrets.read.value"));
    }

    @Test
    void hasPermissionForSecrets_WhenEmptyList_ReturnsTrue() {
        SecurityContextHolder.getContext().setAuthentication(authentication);
        when(authorizationProvider.bulkAuthorize(any(), eq("secrets.read.value"))).thenReturn(true);

        assertTrue(grayskullSecurity.hasPermissionForSecrets(List.of(), "secrets.read.value"));

        verifyNoInteractions(projectRepository);
        verifyNoInteractions(secretRepository);
        verify(authorizationProvider, times(1)).bulkAuthorize(any(), eq("secrets.read.value"));
    }

    @Test
    void hasPermissionForSecrets_WithNullLastKnownVersion_AllowsAuthzCheck() {
        // Verifies null lastKnownVersion (per SecretVersionEntry contract) is accepted and passed through.
        SecurityContextHolder.getContext().setAuthentication(authentication);
        when(authorizationProvider.bulkAuthorize(any(), eq("secrets.read.value")))
                .thenReturn(true);

        List<SecretVersionEntry> entries = List.of(new SecretVersionEntry("proj-a", "s1", null));

        assertTrue(grayskullSecurity.hasPermissionForSecrets(entries, "secrets.read.value"));
        verify(authorizationProvider, times(1))
                .bulkAuthorize(any(), eq("secrets.read.value"));
    }

    @Test
    void checkProviderMetaUpdateAuthorization_NoActorOnExternalProviderSecret_ReturnsFalse() {
        SecurityContextHolder.getContext().setAuthentication(new GrayskullAuthentication("admin", null));
        when(secretRepository.findByProjectIdAndName("p", "s")).thenReturn(Optional.of(Secret.builder().provider("prov").build()));
        assertFalse(grayskullSecurity.checkProviderMetaUpdateAuthorization("p", "s"));
    }

    @Test
    void checkProviderMetaUpdateAuthorization_NoActorOnSelfSecret_ReturnsTrue() {
        SecurityContextHolder.getContext().setAuthentication(new GrayskullAuthentication("admin", null));
        when(secretRepository.findByProjectIdAndName("p", "s")).thenReturn(Optional.of(Secret.builder().provider(PROVIDER_SELF).build()));
        assertTrue(grayskullSecurity.checkProviderMetaUpdateAuthorization("p", "s"));
    }

    @Test
    void checkProviderMetaUpdateAuthorization_ActorOwnsSecretProvider_ReturnsTrue() {
        SecurityContextHolder.getContext().setAuthentication(new GrayskullAuthentication("user", "prov-principal"));
        when(secretRepository.findByProjectIdAndName("p", "s")).thenReturn(Optional.of(Secret.builder().provider("prov").build()));
        when(secretProviderRepository.findByName("prov")).thenReturn(Optional.of(SecretProvider.builder().name("prov").principal("prov-principal").build()));
        assertTrue(grayskullSecurity.checkProviderMetaUpdateAuthorization("p", "s"));
    }

    @Test
    void checkProviderMetaUpdateAuthorization_ActorIsDifferentProvider_ReturnsFalse() {
        SecurityContextHolder.getContext().setAuthentication(new GrayskullAuthentication("user", "other-principal"));
        when(secretRepository.findByProjectIdAndName("p", "s")).thenReturn(Optional.of(Secret.builder().provider("prov").build()));
        when(secretProviderRepository.findByName("prov")).thenReturn(Optional.of(SecretProvider.builder().name("prov").principal("prov-principal").build()));
        assertFalse(grayskullSecurity.checkProviderMetaUpdateAuthorization("p", "s"));
    }

    @Test
    void checkProviderMetaUpdateAuthorization_ActorOnSelfSecret_ReturnsTrue() {
        SecurityContextHolder.getContext().setAuthentication(new GrayskullAuthentication("user", "prov-principal"));
        when(secretRepository.findByProjectIdAndName("p", "s")).thenReturn(Optional.of(Secret.builder().provider(PROVIDER_SELF).build()));
        assertTrue(grayskullSecurity.checkProviderMetaUpdateAuthorization("p", "s"));
    }

    @Test
    void checkProviderMetaUpdateAuthorization_SecretMissing_ReturnsTrue() {
        SecurityContextHolder.getContext().setAuthentication(new GrayskullAuthentication("user", "prov-principal"));
        when(secretRepository.findByProjectIdAndName("p", "s")).thenReturn(Optional.empty());
        assertTrue(grayskullSecurity.checkProviderMetaUpdateAuthorization("p", "s"));
    }

    @Test
    void filterReadable_AllReadable_ReturnsAllAfterOneBulkCall() {
        SecurityContextHolder.getContext().setAuthentication(authentication);
        when(authorizationProvider.bulkAuthorize(any(), eq("secrets.read.value"))).thenReturn(true);
        List<HeldSecret> secrets = List.of(new HeldSecret("proj-a", "s1", 1, 1), new HeldSecret("proj-b", "s2", 2, null));

        assertEquals(secrets, grayskullSecurity.filterReadable(secrets, "secrets.read.value"));
        verify(authorizationProvider, never()).isAuthorized(any(AuthorizationContext.class), any());
        verifyNoInteractions(projectRepository, secretRepository);
    }

    @Test
    void filterReadable_DropsOnlyTheUnreadableEntries() {
        SecurityContextHolder.getContext().setAuthentication(authentication);
        when(authorizationProvider.bulkAuthorize(any(), eq("secrets.read.value"))).thenReturn(false);
        when(authorizationProvider.isAuthorized(any(AuthorizationContext.class), eq("secrets.read.value")))
                .thenAnswer(inv -> !"proj-b".equals(((AuthorizationContext) inv.getArgument(0)).getProjectId()));
        HeldSecret readable = new HeldSecret("proj-a", "s1", 1, null);
        HeldSecret denied = new HeldSecret("proj-b", "s2", 1, null);

        assertEquals(List.of(readable), grayskullSecurity.filterReadable(List.of(readable, denied), "secrets.read.value"));
    }
}
