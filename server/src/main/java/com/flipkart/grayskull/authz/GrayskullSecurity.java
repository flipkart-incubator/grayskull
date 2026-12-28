package com.flipkart.grayskull.authz;

import com.flipkart.grayskull.models.dto.request.HeldSecret;
import com.flipkart.grayskull.models.dto.request.SecretVersionEntry;
import com.flipkart.grayskull.spi.authn.GrayskullAuthentication;
import com.flipkart.grayskull.spi.models.Project;
import com.flipkart.grayskull.spi.models.Secret;
import com.flipkart.grayskull.spi.GrayskullAuthorizationProvider;
import com.flipkart.grayskull.spi.authz.AuthorizationContext;
import com.flipkart.grayskull.spi.repositories.ProjectRepository;
import com.flipkart.grayskull.spi.repositories.SecretProviderRepository;
import com.flipkart.grayskull.spi.repositories.SecretRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.flipkart.grayskull.service.utils.SecretProviderConstants.PROVIDER_SELF;

/**
 * A security facade bean that centralizes authorization logic for use in Spring
 * Security's
 * method security expressions (e.g., {@code @PreAuthorize}).
 * <p>
 * This component acts as a bridge between the application's REST controllers
 * and the underlying
 * {@link GrayskullAuthorizationProvider}, providing convenient methods to check
 * permissions
 * against projects and secrets.
 */
@Component
@RequiredArgsConstructor
public class GrayskullSecurity {

    private final ProjectRepository projectRepository;
    private final SecretRepository secretRepository;
    private final SecretProviderRepository secretProviderRepository;
    private final GrayskullAuthorizationProvider authorizationProvider;

    /**
     * Checks if the current user has permission to perform a project-level action.
     * <p>
     * This method is designed for actions where a secret is not yet involved, such
     * as listing secrets
     * within a project or creating a new one. The project resolution logic
     * (including transient project creation for non-existent projects) is
     * delegated to the repository layer, keeping authorization logic clean
     * and focused on permission evaluation.
     *
     * @param projectId The ID of the project.
     * @param action    The action to authorize (e.g., "LIST_SECRETS",
     *                  "CREATE_SECRET").
     * @return {@code true} if authorized, {@code false} otherwise.
     */
    public boolean hasPermission(String projectId, String action) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        Project project = projectRepository.findByIdOrTransient(projectId);

        AuthorizationContext context = AuthorizationContext.forProject(authentication, project);
        return authorizationProvider.isAuthorized(context, action);
    }

    /**
     * Checks if the current user has permission to perform an action on a specific
     * secret within a project.
     * <p>
     * This method is designed for secret-level operations like reading, updating,
     * or deleting a secret.
     * It handles two key scenarios for non-existent resources:
     * <ul>
     * <li>If the {@code project} does not exist, it returns {@code false}, denying
     * permission.</li>
     * <li>If the {@code project} exists but the {@code secret} does not, it
     * performs a project-level
     * permission check. This allows rules to grant permissions (e.g., for creation)
     * even before the
     * secret resource exists. The service layer is then responsible for returning
     * the appropriate
     * response (e.g., 404 Not Found).</li>
     * </ul>
     *
     * @param projectId  The ID of the project.
     * @param secretName The name of the secret.
     * @param action     The action to authorize (e.g., "READ_SECRET_VALUE").
     * @return {@code true} if authorized, {@code false} otherwise.
     */
    public boolean hasPermission(String projectId, String secretName, String action) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return projectRepository.findById(projectId)
                .map(project -> secretRepository.findByProjectIdAndName(project.getId(), secretName)
                        .map(secret -> {
                            // Secret exists, check with secret context
                            AuthorizationContext context = AuthorizationContext.forSecret(authentication, project,
                                    secret);
                            return authorizationProvider.isAuthorized(context, action);
                        })
                        .orElseGet(() -> {
                            // Secret does not exist, fall back to a project-level check.
                            AuthorizationContext context = AuthorizationContext.forProject(authentication, project);
                            return authorizationProvider.isAuthorized(context, action);
                        }))
                .orElse(false);
    }

    /**
     * Checks if the current user has permission to perform a global-level action
     * <br/>
     * This method is designed for actions that are not project or secret-specific,
     * such as creating other resources like secret providers.
     *
     * @param action     The action to authorize (e.g., "CREATE_PROVIDER").
     * @return {@code true} if authorized, {@code false} otherwise.
     */
    public boolean hasPermission(String action) {
        GrayskullAuthentication authentication = (GrayskullAuthentication) SecurityContextHolder.getContext().getAuthentication();
        return authorizationProvider.isAuthorized(authentication, action);
    }

    /**
     * Batch authorization for a list of (projectId, secretName) pairs.
     *
     * @param entries List of entries each containing a projectId and secretName.
     * @param action  The action to authorize.
     * @return {@code true} if authorized for all entries, {@code false} on first denial.
     */
    public boolean hasPermissionForSecrets(List<SecretVersionEntry> entries, String action) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        List<AuthorizationContext> contexts = entries.stream()
                .map(entry -> AuthorizationContext.forSecret(
                        authentication,
                        Project.builder().id(entry.getProjectId()).build(),
                        Secret.builder()
                                .projectId(entry.getProjectId())
                                .name(entry.getSecretName())
                                .build()))
                .toList();
        return authorizationProvider.bulkAuthorize(contexts, action);
    }

    /**
     * The heartbeat entries the caller may read; the others are dropped, not an error.
     * One bulk check covers the usual all-readable case; only when it denies are entries checked one by one.
     *
     * @param secrets the reported secrets.
     * @param action  The action to authorize.
     * @return the readable entries, in order.
     */
    public List<HeldSecret> filterReadable(List<HeldSecret> secrets, String action) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        List<AuthorizationContext> contexts = secrets.stream()
                .map(secret -> AuthorizationContext.forSecret(
                        authentication,
                        Project.builder().id(secret.getProjectId()).build(),
                        Secret.builder().projectId(secret.getProjectId()).name(secret.getSecretName()).build()))
                .toList();
        if (authorizationProvider.bulkAuthorize(contexts, action)) {
            return secrets;
        }
        return java.util.stream.IntStream.range(0, secrets.size())
                .filter(i -> authorizationProvider.isAuthorized(contexts.get(i), action))
                .mapToObj(secrets::get)
                .toList();
    }

    /**
     * Delegation check for provider metadata updates; the {@code secrets.update.metadata} permission check
     * decides whether the user may update the secret at all.
     * <ul>
     * <li>SELF secrets pass this check, with or without an actor.</li>
     * <li>For secrets managed by an external provider, only a delegated request (actor present) whose actor is
     * that provider's registered principal passes, so one provider cannot update another's secrets.</li>
     * <li>If the secret does not exist, the check passes so the service layer returns 404.</li>
     * </ul>
     *
     * @param projectId  The ID of the project.
     * @param secretName The name of the secret.
     */
    public boolean checkProviderMetaUpdateAuthorization(String projectId, String secretName) {
        GrayskullAuthentication authentication = (GrayskullAuthentication) SecurityContextHolder.getContext().getAuthentication();
        String actorName = authentication.getActor();
        return secretRepository.findByProjectIdAndName(projectId, secretName)
                .map(secret -> PROVIDER_SELF.equals(secret.getProvider())
                        || actorName != null && secretProviderRepository.findByName(secret.getProvider())
                        .filter(secretProvider -> actorName.equals(secretProvider.getPrincipal()))
                        .isPresent())
                .orElse(true);
    }

    /**
     * Checks for authorization with respect to user delegation. for 'SELF' provider, it does not check for actor name.
     * for other providers, it checks if the actor is the one registered with the provider.
     * @param providerName the secret provider name
     */
    public boolean checkProviderAuthorization(String providerName) {
        if (PROVIDER_SELF.equals(providerName)) {
            return true;
        }
        GrayskullAuthentication authentication = (GrayskullAuthentication) SecurityContextHolder.getContext().getAuthentication();
        String actorName = authentication.getActor();
        if (actorName == null) {
            throw new AccessDeniedException("Expected an actor name for the " + providerName + " managed secrets");
        }
        return secretProviderRepository.findByName(providerName)
                .filter(secretProvider -> secretProvider.getPrincipal().equals(actorName))
                .isPresent();
    }
}
