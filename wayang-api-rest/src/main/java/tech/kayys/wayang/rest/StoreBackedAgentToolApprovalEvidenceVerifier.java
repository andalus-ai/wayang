package tech.kayys.wayang.rest;

import java.time.Clock;

import tech.kayys.wayang.agent.AgentToolApprovalReceiptStore;
import tech.kayys.wayang.agent.AgentToolInvocationAuthorizer;
import tech.kayys.wayang.runtime.ToolOperationDescriptor;

/** Adapts the durable one-time receipt store to the REST invocation authorization boundary. */
public final class StoreBackedAgentToolApprovalEvidenceVerifier implements AgentToolApprovalEvidenceVerifier {
    private final AgentToolApprovalReceiptStore receipts;
    private final Clock clock;

    public StoreBackedAgentToolApprovalEvidenceVerifier(AgentToolApprovalReceiptStore receipts, Clock clock) {
        this.receipts = java.util.Objects.requireNonNull(receipts, "receipts");
        this.clock = java.util.Objects.requireNonNull(clock, "clock");
    }

    @Override
    public boolean verifyAndConsume(AgentToolInvocationAuthorizer.Request request, ToolOperationDescriptor operation) {
        if (request == null || operation == null || request.approvalReceipt() == null || request.runId() == null) {
            return false;
        }
        try {
            var binding = new AgentToolApprovalReceiptStore.Binding(request.tenantId(), request.projectId(),
                    request.runId(), request.actorId(), request.agentId(), request.toolName(),
                    request.connectorType(), request.operationId(), request.operationVersion(),
                    request.connectionRef(), request.arguments());
            return receipts.consume(request.approvalReceipt(), binding, clock.instant());
        } catch (IllegalArgumentException invalidBinding) {
            return false;
        }
    }
}
