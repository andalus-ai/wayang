package tech.kayys.wayang.rag;

/** Approval quorum and separation-of-duties rules, independent of authentication providers. */
public record KnowledgeSchemaApprovalPolicy(int requiredApprovals, boolean requireDistinctApprovers) {
    public KnowledgeSchemaApprovalPolicy {
        if (requiredApprovals < 1 || requiredApprovals > 20) {
            throw new RagException("requiredApprovals must be between 1 and 20");
        }
    }

    public static KnowledgeSchemaApprovalPolicy secureDefaults() {
        return new KnowledgeSchemaApprovalPolicy(2, true);
    }

    public static KnowledgeSchemaApprovalPolicy singleApprover() {
        return new KnowledgeSchemaApprovalPolicy(1, true);
    }
}
