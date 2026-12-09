package tech.kayys.wayang.rag;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Immutable tenant policy revisions with an atomically managed active-version pointer. */
public interface TenantKnowledgeSchemaApprovalPolicyStore {
    /** Returns the active revision, creating version 1 from defaults when this tenant has no policy yet. */
    KnowledgeSchemaApprovalPolicyVersion activeOrCreateDefault(String tenantId, KnowledgeSchemaApprovalPolicy defaults,
            String actor, Instant at);

    /**
     * Creates and activates the next immutable revision only when the tenant's current generation
     * equals expectedGeneration. Implementations must check and advance the generation atomically.
     */
    KnowledgeSchemaApprovalPolicyVersion createNext(String tenantId, KnowledgeSchemaApprovalPolicy policy,
            java.util.Set<String> eligibleApprovers, String actor, String reason, Instant at,
            long expectedGeneration);

    /** Returns the active policy and generation; an unconfigured tenant has generation zero and no active policy. */
    KnowledgeSchemaApprovalPolicyState state(String tenantId);

    Optional<KnowledgeSchemaApprovalPolicyVersion> active(String tenantId);

    Optional<KnowledgeSchemaApprovalPolicyVersion> find(String tenantId, int version);

    List<KnowledgeSchemaApprovalPolicyVersion> history(String tenantId, int limit);
}
