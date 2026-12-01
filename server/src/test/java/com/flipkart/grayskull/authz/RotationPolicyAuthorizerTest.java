package com.flipkart.grayskull.authz;

import com.flipkart.grayskull.spi.models.enums.PolicyScope;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RotationPolicyAuthorizerTest {

    private final GrayskullSecurity security = mock(GrayskullSecurity.class);
    private final RotationPolicyAuthorizer authorizer = new RotationPolicyAuthorizer(security);

    @Test
    void global_needsTheGlobalPermission() {
        when(security.hasPermission("policies.read")).thenReturn(true);
        assertTrue(authorizer.canAccess(PolicyScope.GLOBAL, null, "policies.read"));

        when(security.hasPermission("policies.read")).thenThrow(new AccessDeniedException("no"));
        assertFalse(authorizer.isSuperadmin("policies.read"));
        assertThrows(AccessDeniedException.class, () -> authorizer.check(PolicyScope.GLOBAL, null, "policies.read"));
    }

    @Test
    void project_needsThePermissionOnTheProject() {
        when(security.hasPermission("payments", "policies.update")).thenReturn(true);
        assertTrue(authorizer.canAccess(PolicyScope.PROJECT, "payments", "policies.update"));

        when(security.hasPermission("other", "policies.update")).thenReturn(false);
        assertFalse(authorizer.canAccess(PolicyScope.PROJECT, "other", "policies.update"));
    }

    @Test
    void project_superadminWithoutProjectPermissionIsDenied() {
        // same as the secret APIs: an unknown project id has no role binding, so it is rejected even for a superadmin
        when(security.hasPermission("policies.update")).thenReturn(true);
        when(security.hasPermission("unknown", "policies.update")).thenThrow(new AccessDeniedException("no"));

        AccessDeniedException e = assertThrows(AccessDeniedException.class,
                () -> authorizer.check(PolicyScope.SECRET, "unknown", "policies.update"));
        assertTrue(e.getMessage().contains("project unknown"));
        verify(security, never()).hasPermission("policies.update");
    }
}
