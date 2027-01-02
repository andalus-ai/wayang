package tech.kayys.wayang.rest;

import tech.kayys.wayang.integration.spi.agent.AgentToolAuthorization;
import tech.kayys.wayang.integration.spi.agent.AgentToolDescriptor;
import tech.kayys.wayang.integration.spi.agent.AgentToolInvocation;
import tech.kayys.wayang.integration.spi.connector.ConnectorConfiguration;

/**
 * Resolves non-secret connector properties and opaque secret references from the already
 * authorized project connection. Implementations must not read credentials from tool arguments.
 */
@FunctionalInterface
public interface AgentToolConnectorConfigurationFactory {
    ConnectorConfiguration create(AgentToolDescriptor descriptor, AgentToolInvocation invocation,
            AgentToolAuthorization authorization);
}
