package tech.kayys.wayang.rag;

import java.util.List;
import java.util.Optional;

/**
 * Persistence SPI for schema publication, activation pointers and append-only governance history.
 * Implementations must make each state transition and its event atomic.
 */
public interface TenantKnowledgeSchemaGovernanceStore {

    /** Publishes an immutable schema version. Identical repeated publication is idempotent. */
    void publish(KnowledgeSchemaPublication publication);

    /**
     * Atomically consumes one approved request and publishes its exact schema version.
     * Implementations must verify the persisted request, digest, quorum and single-use invariant
     * in the same transaction as publication and both audit events.
     */
    void publishApproved(KnowledgeSchemaPublication publication, KnowledgeSchemaApprovalRequest approval);

    /**
     * Activates a published version if the current generation equals expectedGeneration.
     * A successful transition increments the generation and appends an event atomically.
     */
    KnowledgeSchemaActivationState activate(String tenantId, String schemaId, String version,
            long expectedGeneration, String actor, String reason, java.time.Instant at);

    /** Deactivates the active version using the same optimistic-concurrency contract. */
    KnowledgeSchemaActivationState deactivate(String tenantId, String schemaId,
            long expectedGeneration, String actor, String reason, java.time.Instant at);

    Optional<KnowledgeSchemaPublication> publication(String tenantId, String schemaId, String version);

    List<KnowledgeSchemaPublication> publications(String tenantId, String schemaId);

    KnowledgeSchemaActivationState activationState(String tenantId, String schemaId);

    /** Newest first, bounded by limit. */
    List<KnowledgeSchemaGovernanceEvent> history(String tenantId, String schemaId, int limit);
}
