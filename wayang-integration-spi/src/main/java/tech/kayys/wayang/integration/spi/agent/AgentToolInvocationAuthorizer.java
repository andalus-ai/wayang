package tech.kayys.wayang.integration.spi.agent;

/**
 * Mandatory runtime authorization hook. Implementations must re-resolve tenant/project
 * connection ownership, operation permissions, actor rights and approval receipts for every call.
 *
 * @return safe authorization metadata for the provider; never return credentials or secret values
 */
@FunctionalInterface
public interface AgentToolInvocationAuthorizer {
    AgentToolAuthorization authorize(AgentToolInvocation invocation, AgentToolDescriptor descriptor);
}
