package tech.kayys.wayang.rag;

/** Approval quorum; every approval must come from a distinct authenticated actor. */
public record KnowledgeSchemaApprovalPolicy(int requiredApprovals) {
    public KnowledgeSchemaApprovalPolicy {
        if (requiredApprovals < 1 || requiredApprovals > 20) {
            throw new RagException("requiredApprovals must be between 1 and 20");
        }
    }

    public static KnowledgeSchemaApprovalPolicy secureDefaults() {
        return new KnowledgeSchemaApprovalPolicy(2);
    }

    public static KnowledgeSchemaApprovalPolicy singleApprover() {
        return new KnowledgeSchemaApprovalPolicy(1);
    }
}
