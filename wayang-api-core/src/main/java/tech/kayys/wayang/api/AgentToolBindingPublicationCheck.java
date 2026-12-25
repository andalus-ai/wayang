package tech.kayys.wayang.api;

import java.util.List;

import tech.kayys.wayang.agent.AgentSpec;
import tech.kayys.wayang.runtime.OAuthProviderBindings;

/**
 * Application boundary for checking operation/connection bindings before an agent definition
 * becomes an immutable published version.
 *
 * <p>The REST composition layer supplies the live operation catalog and project connection
 * resolver. Embedded deployments without that integration fail closed for OAuth-backed or
 * explicitly-bound tools.</p>
 */
@FunctionalInterface
public interface AgentToolBindingPublicationCheck {

    List<String> validate(Principal principal, String projectId, AgentSpec agent);

    static AgentToolBindingPublicationCheck unconfigured() {
        return (principal, projectId, agent) -> agent.tools().stream()
                .filter(tool -> tool.config().containsKey("binding")
                        || OAuthProviderBindings.providerFor(tool.type()).isPresent())
                .map(tool -> "Tool '" + tool.name()
                        + "': publish-time operation/connection validation is not configured")
                .toList();
    }
}
