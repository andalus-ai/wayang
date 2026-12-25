package tech.kayys.wayang.rest;

import java.util.Set;

import tech.kayys.wayang.api.oauth.ProjectConnectionService;
import tech.kayys.wayang.runtime.AgentToolBindingValidator;

/**
 * Bridges the API-owned project connection registry to the engine-neutral publish validator.
 *
 * <p>This adapter lives in the application layer intentionally: wayang-runtime must remain
 * independent of OAuth persistence and REST/API implementation types. The registry re-resolves
 * the project alias and current OAuth connection state for each validation lookup.</p>
 */
public final class ProjectConnectionBindingResolver {

    private ProjectConnectionBindingResolver() {
    }

    public static AgentToolBindingValidator.ConnectionResolver from(ProjectConnectionService connections) {
        java.util.Objects.requireNonNull(connections, "connections");
        return (tenantId, projectId, reference) -> connections.resolveConnected(tenantId, projectId, reference)
                .map(ProjectConnectionBindingResolver::snapshot);
    }

    static AgentToolBindingValidator.ConnectionSnapshot snapshot(ProjectConnectionService.Resolved resolved) {
        java.util.Objects.requireNonNull(resolved, "resolved");
        return new AgentToolBindingValidator.ConnectionSnapshot(
                resolved.reference(),
                resolved.tenantId(),
                resolved.projectId(),
                resolved.provider(),
                AgentToolBindingValidator.ConnectionStatus.CONNECTED,
                Set.copyOf(resolved.grantedScopes()));
    }
}
