package tech.kayys.wayang.rag;

import java.time.Instant;

/** Immutable audit event for one approval-request lifecycle transition. */
public record KnowledgeSchemaApprovalEvent(
        String tenantId,
        String requestId,
        Type type,
        String actor,
        String reason,
        KnowledgeSchemaApprovalDecision.Outcome decision,
        KnowledgeSchemaApprovalRequest.Status resultingStatus,
        Instant occurredAt) {
    public enum Type { REQUESTED, DECISION_RECORDED, PUBLISHED, REVOKED, EXPIRED }

    public KnowledgeSchemaApprovalEvent {
        tenantId = required(tenantId, "tenantId", 200);
        requestId = required(requestId, "requestId", 100);
        actor = required(actor, "actor", 200);
        reason = required(reason, "reason", 1000);
        if (type == null || resultingStatus == null || occurredAt == null) {
            throw new RagException("approval audit event is incomplete");
        }
        if ((type == Type.DECISION_RECORDED) != (decision != null)) {
            throw new RagException("only decision events carry a decision outcome");
        }
    }

    private static String required(String value, String field, int max) {
        if (value == null || value.isBlank() || value.length() > max) {
            throw new RagException(field + " must contain 1.." + max + " characters");
        }
        return value.strip();
    }
}
