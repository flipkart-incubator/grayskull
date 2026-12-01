package com.flipkart.grayskull.authz;

import com.flipkart.grayskull.spi.models.enums.PolicyScope;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.function.BooleanSupplier;

/** Scope-based authz: GLOBAL needs the global permission, PROJECT/SECRET need it on the project. */
@Component
@RequiredArgsConstructor
public class RotationPolicyAuthorizer {

    public static final String CREATE = "policies.create";
    public static final String READ = "policies.read";
    public static final String UPDATE = "policies.update";
    public static final String DELETE = "policies.delete";

    private final GrayskullSecurity grayskullSecurity;

    public boolean isSuperadmin(String action) {
        return allowed(() -> grayskullSecurity.hasPermission(action));
    }

    public boolean canAccess(PolicyScope scope, String project, String action) {
        if (scope == PolicyScope.GLOBAL) {
            return isSuperadmin(action);
        }
        return allowed(() -> grayskullSecurity.hasPermission(project, action));
    }

    public void check(PolicyScope scope, String project, String action) {
        if (!canAccess(scope, project, action)) {
            String target = scope == PolicyScope.GLOBAL ? "GLOBAL rotation policies"
                    : scope + " rotation policies of project " + project;
            throw new AccessDeniedException("Not authorized to perform " + action + " on " + target);
        }
    }

    private static boolean allowed(BooleanSupplier check) {
        try {
            return check.getAsBoolean();
        } catch (AccessDeniedException e) {
            return false;
        }
    }
}
