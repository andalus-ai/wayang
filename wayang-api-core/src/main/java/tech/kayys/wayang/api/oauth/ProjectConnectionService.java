package tech.kayys.wayang.api.oauth;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.project.ProjectStore;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Manages project-owned aliases to existing tenant OAuth connections.
 *
 * <p>Binding an account to a project is an explicit project permission boundary. The service never
 * copies credentials and always re-checks the live OAuth connection when resolving a reference.</p>
 */
public final class ProjectConnectionService {

    private static final Pattern REFERENCE = Pattern.compile("[A-Za-z][A-Za-z0-9._-]{0,63}");

    /** Safe metadata for Studio; contains no OAuth client secret or token. */
    public record View(String reference, String connectionId, String provider, List<String> grantedScopes,
            String status, String createdBy) {
        public View {
            grantedScopes = List.copyOf(grantedScopes);
        }
    }

    /** Trusted runtime metadata. A missing or revoked connection is never returned as resolved. */
    public record Resolved(String tenantId, String projectId, String reference, String connectionId,
            String provider, List<String> grantedScopes) {
        public Resolved {
            grantedScopes = List.copyOf(grantedScopes);
        }
    }

    private final ProjectConnectionStore references;
    private final ProjectStore projects;
    private final OAuthStore oauth;
    private final Clock clock;

    public ProjectConnectionService(ProjectConnectionStore references, ProjectStore projects, OAuthStore oauth, Clock clock) {
        this.references = java.util.Objects.requireNonNull(references, "references");
        this.projects = java.util.Objects.requireNonNull(projects, "projects");
        this.oauth = java.util.Objects.requireNonNull(oauth, "oauth");
        this.clock = java.util.Objects.requireNonNull(clock, "clock");
    }

    /** Creates a stable alias. Rebinding requires deleting the old alias first. */
    public View bind(Principal principal, String projectId, String reference, String connectionId) {
        requireProject(principal, Permission.SECRET_MANAGE, projectId);
        validateReference(reference);
        if (connectionId == null || !connectionId.matches("[A-Za-z0-9_-]{1,60}")) {
            throw ApiException.badRequest("Invalid OAuth connection id");
        }
        OAuthConnection connection = oauth.get(principal.tenantId(), connectionId)
                .orElseThrow(() -> ApiException.notFound("OAuth connection"));
        if (connection.status() != OAuthConnection.Status.CONNECTED) {
            throw ApiException.badRequest("Only connected OAuth accounts can be bound to a project");
        }
        var now = clock.instant();
        var record = new ProjectConnectionReference(principal.tenantId(), projectId, reference, connectionId,
                principal.userId(), now, now);
        references.create(record);
        return view(record, connection);
    }

    public List<View> list(Principal principal, String projectId) {
        requireProject(principal, Permission.SECRET_LIST, projectId);
        return references.list(principal.tenantId(), projectId).stream()
                .map(record -> {
                    OAuthConnection connection = oauth.get(principal.tenantId(), record.connectionId()).orElse(null);
                    return connection == null ? unavailable(record) : view(record, connection);
                }).toList();
    }

    public void delete(Principal principal, String projectId, String reference) {
        requireProject(principal, Permission.SECRET_MANAGE, projectId);
        validateReference(reference);
        if (!references.delete(principal.tenantId(), projectId, reference)) {
            throw ApiException.notFound("Project connection reference");
        }
    }

    /** Internal resolver for publish/runtime policy checks. It deliberately returns metadata only. */
    public Optional<Resolved> resolveConnected(String tenantId, String projectId, String reference) {
        if (tenantId == null || projectId == null || reference == null
                || projects.get(tenantId, projectId).isEmpty()) {
            return Optional.empty();
        }
        ProjectConnectionReference binding = references.get(tenantId, projectId, reference).orElse(null);
        if (binding == null) return Optional.empty();
        OAuthConnection connection = oauth.get(tenantId, binding.connectionId()).orElse(null);
        if (connection == null || connection.status() != OAuthConnection.Status.CONNECTED) {
            return Optional.empty();
        }
        return Optional.of(new Resolved(tenantId, projectId, reference, connection.id(),
                connection.provider(), connection.scopes()));
    }

    public int deleteProjectReferences(String tenantId, String projectId) {
        return references.deleteProject(tenantId, projectId);
    }

    public int deleteConnectionReferences(String tenantId, String connectionId) {
        return references.deleteConnection(tenantId, connectionId);
    }

    private void requireProject(Principal principal, Permission permission, String projectId) {
        if (principal == null) throw new ApiException(ApiException.Code.UNAUTHORIZED, "Not authenticated");
        if (projectId == null || projectId.isBlank()) throw ApiException.badRequest("Project id is required");
        if (!principal.can(permission, projectId)) throw ApiException.forbidden(permission);
        if (projects.get(principal.tenantId(), projectId).isEmpty()) {
            throw ApiException.notFound("Project");
        }
    }

    private static void validateReference(String reference) {
        if (reference == null || !REFERENCE.matcher(reference).matches()) {
            throw ApiException.badRequest("Project connection reference must match " + REFERENCE.pattern());
        }
    }

    private static View view(ProjectConnectionReference record, OAuthConnection connection) {
        return new View(record.reference(), record.connectionId(), connection.provider(), connection.scopes(),
                connection.status().name(), record.createdBy());
    }

    private static View unavailable(ProjectConnectionReference record) {
        return new View(record.reference(), record.connectionId(), null, List.of(), "UNAVAILABLE", record.createdBy());
    }
}
