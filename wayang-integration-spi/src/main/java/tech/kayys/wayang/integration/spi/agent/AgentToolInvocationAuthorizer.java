package tech.kayys.wayang.integration.spi.agent;
/** Mandatory authorization boundary; returns safe metadata for the provider, never credentials. */
@FunctionalInterface
public interface AgentToolInvocationAuthorizer {
 AgentToolAuthorization authorize(AgentToolInvocation invocation,AgentToolDescriptor descriptor);
}
