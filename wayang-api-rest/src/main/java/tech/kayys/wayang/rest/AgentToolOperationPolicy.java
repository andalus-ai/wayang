package tech.kayys.wayang.rest;

import tech.kayys.wayang.agent.AgentToolInvocationAuthorizer;
import tech.kayys.wayang.runtime.ToolOperationDescriptor;

/**
 * Host-owned authorization policy for a specific actor and operation.
 *
 * <p>Implementations must resolve current user/project permissions. Descriptor access and OAuth
 * scopes are additional constraints, not permission grants. The REST host denies calls when no
 * policy provider is installed.</p>
 */
@FunctionalInterface
public interface AgentToolOperationPolicy {

    boolean isAllowed(AgentToolInvocationAuthorizer.Request request, ToolOperationDescriptor operation);
}
