package tech.kayys.wayang.integration.spi.agent;

import java.time.Instant;
import java.util.Objects;

/** Invocation context supplied by the trusted agent runtime, never constructed from model arguments alone. */
public record AgentToolInvocation(
        String invocationId,
        String toolId,
        String toolName,
        String tenantId,
        String projectId,
        String agentId,
        String runId,
        String actorId,
        String connectionRef,
        String approvalReceipt,
        boolean humanApproved,
        Instant deadline,
        String correlationId,
        byte[] input) {
    public AgentToolInvocation {
        invocationId = required(invocationId, "invocationId");
        toolId = required(toolId, "toolId");
        toolName = required(toolName, "toolName");
        tenantId = required(tenantId, "tenantId");
        projectId = required(projectId, "projectId");
        agentId = required(agentId, "agentId");
        runId = required(runId, "runId");
        actorId = optional(actorId);
        connectionRef = optional(connectionRef);
        approvalReceipt = optional(approvalReceipt);
        if (humanApproved && approvalReceipt == null) {
            throw new IllegalArgumentException("An approved invocation requires an approval receipt");
        }
        Objects.requireNonNull(deadline, "deadline");
        correlationId = required(correlationId, "correlationId");
        input = Objects.requireNonNull(input, "input").clone();
    }

    /** Source-compatible constructor for callers created before explicit tool/connection binding metadata. */
    public AgentToolInvocation(String invocationId, String toolId, String tenantId, String projectId,
            String agentId, String runId, String actorId, String approvalReceipt, Instant deadline,
            String correlationId, byte[] input) {
        this(invocationId, toolId, toolId, tenantId, projectId, agentId, runId, actorId,
                null, approvalReceipt, approvalReceipt != null && !approvalReceipt.isBlank(),
                deadline, correlationId, input);
    }

    @Override public byte[] input() { return input.clone(); }

    private static String required(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank() || !value.equals(value.trim())) throw new IllegalArgumentException(field + " must be non-blank and trimmed");
        return value;
    }

    private static String optional(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
