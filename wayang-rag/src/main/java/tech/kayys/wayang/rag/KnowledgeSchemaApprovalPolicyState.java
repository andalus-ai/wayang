package tech.kayys.wayang.rag;

/** Tenant approval-policy pointer and its optimistic-concurrency generation. */
public record KnowledgeSchemaApprovalPolicyState(
        String tenantId,
        long generation,
        KnowledgeSchemaApprovalPolicyVersion activePolicy) {
    public KnowledgeSchemaApprovalPolicyState {
        if (tenantId == null || tenantId.isBlank() || tenantId.length() > 200) {
            throw new RagException("tenantId is required");
        }
        tenantId = tenantId.strip();
        if (generation < 0) throw new RagException("policy generation cannot be negative");
        if (activePolicy != null && !tenantId.equals(activePolicy.tenantId())) {
            throw new RagException("active policy must belong to the same tenant");
        }
    }

    public boolean configured() {
        return activePolicy != null;
    }
}
