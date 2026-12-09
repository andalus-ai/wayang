package tech.kayys.wayang.rag;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/** Immutable approval lifecycle snapshot bound to one exact tenant schema version and digest. */
public record KnowledgeSchemaApprovalRequest(
        String requestId,
        String tenantId,
        String schemaId,
        String schemaVersion,
        String schemaDigest,
        String requestedBy,
        String reason,
        int requiredApprovals,
        int approvalPolicyVersion,
        String approvalPolicyDigest,
        Set<String> eligibleApprovers,
        Instant createdAt,
        Instant expiresAt,
        Status status,
        List<KnowledgeSchemaApprovalDecision> decisions) {

    public enum Status { PENDING, APPROVED, PUBLISHED, REJECTED, REVOKED, EXPIRED }

    public KnowledgeSchemaApprovalRequest {
        requestId = required(requestId, "requestId", 100);
        tenantId = required(tenantId, "tenantId", 200);
        schemaId = required(schemaId, "schemaId", 200);
        schemaVersion = required(schemaVersion, "schemaVersion", 100);
        schemaDigest = required(schemaDigest, "schemaDigest", 64).toLowerCase(java.util.Locale.ROOT);
        if (!schemaDigest.matches("[0-9a-f]{64}")) throw new RagException("schemaDigest must be a SHA-256 hex digest");
        requestedBy = required(requestedBy, "requestedBy", 200);
        reason = required(reason, "reason", 1000);
        if (requiredApprovals < 1 || requiredApprovals > 20) throw new RagException("requiredApprovals must be between 1 and 20");
        if (approvalPolicyVersion < 0) throw new RagException("approvalPolicyVersion cannot be negative");
        approvalPolicyDigest = required(approvalPolicyDigest, "approvalPolicyDigest", 64).toLowerCase(java.util.Locale.ROOT);
        if (!approvalPolicyDigest.matches("[0-9a-f]{64}")) throw new RagException("approvalPolicyDigest must be a SHA-256 hex digest");
        if (approvalPolicyVersion > 0 && approvalPolicyDigest.matches("0{64}")) {
            throw new RagException("a versioned approval request must pin a non-zero policy digest");
        }
        eligibleApprovers = eligibleApprovers == null ? Set.of() : Set.copyOf(
                eligibleApprovers.stream().map(actor -> required(actor, "eligibleApprover", 200)).toList());
        if (!eligibleApprovers.isEmpty() && eligibleApprovers.size() < requiredApprovals) {
            throw new RagException("eligible approver set must contain at least the required quorum");
        }
        if (createdAt == null || expiresAt == null || !expiresAt.isAfter(createdAt)) {
            throw new RagException("approval request expiry must be after creation");
        }
        if (status == null) throw new RagException("approval request status is required");
        decisions = decisions == null ? List.of() : List.copyOf(decisions);
        long uniqueActors = decisions.stream().map(KnowledgeSchemaApprovalDecision::actor).distinct().count();
        if (uniqueActors != decisions.size()) throw new RagException("an actor may decide an approval request only once");
    }

    /** Compatibility constructor for legacy callers; policy version 0 denotes a pre-registry snapshot. */
    public KnowledgeSchemaApprovalRequest(String requestId, String tenantId, String schemaId, String schemaVersion,
            String schemaDigest, String requestedBy, String reason, int requiredApprovals,
            Instant createdAt, Instant expiresAt, Status status, List<KnowledgeSchemaApprovalDecision> decisions) {
        this(requestId, tenantId, schemaId, schemaVersion, schemaDigest, requestedBy, reason, requiredApprovals,
                0, "0000000000000000000000000000000000000000000000000000000000000000",
                Set.of(), createdAt, expiresAt, status, decisions);
    }

    public long approvalCount() {
        return decisions.stream().filter(d -> d.outcome() == KnowledgeSchemaApprovalDecision.Outcome.APPROVE).count();
    }

    private static String required(String value, String field, int max) {
        if (value == null || value.isBlank() || value.length() > max) {
            throw new RagException(field + " must contain 1.." + max + " characters");
        }
        return value.strip();
    }
}
