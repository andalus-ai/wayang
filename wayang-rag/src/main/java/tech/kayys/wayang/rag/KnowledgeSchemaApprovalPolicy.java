package tech.kayys.wayang.rag;

import java.time.Duration;

/** Approval quorum and bounded request lifetime; every approval comes from a distinct authenticated actor. */
public record KnowledgeSchemaApprovalPolicy(int requiredApprovals, Duration maximumRequestLifetime) {
    public KnowledgeSchemaApprovalPolicy {
        if (requiredApprovals < 1 || requiredApprovals > 20) {
            throw new RagException("requiredApprovals must be between 1 and 20");
        }
        if (maximumRequestLifetime == null || maximumRequestLifetime.isZero()
                || maximumRequestLifetime.isNegative()
                || maximumRequestLifetime.compareTo(Duration.ofDays(365)) > 0) {
            throw new RagException("maximumRequestLifetime must be between 1 second and 365 days");
        }
    }

    /** Backward-compatible constructor using the secure 30-day maximum lifetime. */
    public KnowledgeSchemaApprovalPolicy(int requiredApprovals) {
        this(requiredApprovals, Duration.ofDays(30));
    }

    public static KnowledgeSchemaApprovalPolicy secureDefaults() {
        return new KnowledgeSchemaApprovalPolicy(2, Duration.ofDays(30));
    }

    public static KnowledgeSchemaApprovalPolicy singleApprover() {
        return new KnowledgeSchemaApprovalPolicy(1, Duration.ofDays(7));
    }
}
