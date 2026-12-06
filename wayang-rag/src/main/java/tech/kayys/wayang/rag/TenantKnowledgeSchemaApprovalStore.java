package tech.kayys.wayang.rag;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Tenant-scoped persistence contract for approval requests.
 * Implementations must serialize decisions per request and persist each decision and
 * resulting status transition atomically. This SPI does not replace authorization.
 */
public interface TenantKnowledgeSchemaApprovalStore {
    void create(KnowledgeSchemaApprovalRequest request);

    Optional<KnowledgeSchemaApprovalRequest> find(String tenantId, String requestId);

    List<KnowledgeSchemaApprovalRequest> list(String tenantId, int limit);

    KnowledgeSchemaApprovalRequest decide(String tenantId, String requestId, String actor,
            KnowledgeSchemaApprovalDecision.Outcome outcome, String reason, Instant at);

    KnowledgeSchemaApprovalRequest revoke(String tenantId, String requestId, String actor,
            String reason, Instant at);

    /** Marks an expired pending request; safe to call repeatedly. */
    KnowledgeSchemaApprovalRequest expire(String tenantId, String requestId, Instant at);

    /** Immutable, oldest-first lifecycle audit history, bounded by limit. */
    List<KnowledgeSchemaApprovalEvent> history(String tenantId, String requestId, int limit);
}
