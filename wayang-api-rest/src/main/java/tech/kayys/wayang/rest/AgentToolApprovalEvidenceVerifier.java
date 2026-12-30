package tech.kayys.wayang.rest;

import tech.kayys.wayang.agent.AgentToolInvocationAuthorizer;
import tech.kayys.wayang.runtime.ToolOperationDescriptor;

/**
 * Host-owned verification of a one-time approval receipt for an approval-gated agent tool call.
 *
 * <p>Implementations must resolve the receipt from trusted durable state and bind it to the
 * tenant, project, trusted run id, actor, agent, tool, operation/version and exact arguments. They must
 * atomically consume it so a receipt cannot authorize a replay. Never accept a receipt merely
 * because it was supplied in workflow variables or by the model.</p>
 */
@FunctionalInterface
public interface AgentToolApprovalEvidenceVerifier {

    boolean verifyAndConsume(AgentToolInvocationAuthorizer.Request request, ToolOperationDescriptor operation);
}
