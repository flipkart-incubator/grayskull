package com.flipkart.grayskull.authz;

import com.flipkart.grayskull.spi.models.enums.PolicyScope;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.function.BooleanSupplier;

/**
 * Authorization for rotation policies. Which check applies depends on the scope of the policy, which for get, update
 * and delete is only known after loading it, so the checks run in the service instead of {@code @PreAuthorize}.
 * <ul>
 *     <li>GLOBAL: the global permission (superadmin).</li>
 *     <li>PROJECT / SECRET: the permission on the policy's project (project admin), or the global permission.</li>
 * </ul>
 * Authorization providers may either return false or throw {@link AccessDeniedException}; both count as a denial.
 */
@Component
@RequiredArgsConstructor
public class RotationPolicyAuthorizer {

    public static final String CREATE = "policies.create";
    public static final String READ = "policies.read";
    public static final String UPDATE = "policies.update";
    public static final String DELETE = "policies.delete";

    private final GrayskullSecurity grayskullSecurity;

    /**
     * Whether the caller has the action at the global level.
     */
    public boolean isSuperadmin(String action) {
        return allowed(() -> grayskullSecurity.hasPermission(action));
    }

    public boolean canAccess(PolicyScope scope, String project, String action) {
        if (scope == PolicyScope.GLOBAL || project == null) {
            return isSuperadmin(action);
        }
        return allowed(() -> grayskullSecurity.hasPermission(project, action)) || isSuperadmin(action);
    }

    /**
     * @throws AccessDeniedException if the caller may not perform the action on policies at this scope
     */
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
