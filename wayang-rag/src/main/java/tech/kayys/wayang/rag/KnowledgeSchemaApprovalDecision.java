package tech.kayys.wayang.rag;

import java.time.Instant;

/** One immutable decision by an authenticated approver. */
public record KnowledgeSchemaApprovalDecision(
        String actor, Outcome outcome, String reason, Instant decidedAt) {
    public enum Outcome { APPROVE, REJECT }

    public KnowledgeSchemaApprovalDecision {
        actor = required(actor, "actor", 200);
        if (outcome == null) throw new RagException("decision outcome is required");
        reason = required(reason, "reason", 1000);
        if (decidedAt == null) throw new RagException("decision time is required");
    }

    private static String required(String value, String field, int max) {
        if (value == null || value.isBlank() || value.length() > max) {
            throw new RagException(field + " must contain 1.." + max + " characters");
        }
        return value.strip();
    }
}
