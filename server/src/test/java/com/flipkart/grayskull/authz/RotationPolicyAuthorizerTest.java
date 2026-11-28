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
    void project_passesForProjectAdminOrSuperadmin() {
        when(security.hasPermission("payments", "policies.update")).thenReturn(true);
        assertTrue(authorizer.canAccess(PolicyScope.PROJECT, "payments", "policies.update"));
        verify(security, never()).hasPermission("policies.update");

        when(security.hasPermission("other", "policies.update")).thenThrow(new AccessDeniedException("no"));
        when(security.hasPermission("policies.update")).thenReturn(true);
        assertDoesNotThrow(() -> authorizer.check(PolicyScope.SECRET, "other", "policies.update"));

        when(security.hasPermission("policies.update")).thenReturn(false);
        AccessDeniedException e = assertThrows(AccessDeniedException.class,
                () -> authorizer.check(PolicyScope.SECRET, "other", "policies.update"));
        assertTrue(e.getMessage().contains("project other"));
    }
}
