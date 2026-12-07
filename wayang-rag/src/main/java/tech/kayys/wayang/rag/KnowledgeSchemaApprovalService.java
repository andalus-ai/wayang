package tech.kayys.wayang.rag;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Tenant-bound approval request orchestration over an exact registered schema version. */
public final class KnowledgeSchemaApprovalService {
    private final TenantKnowledgeSchemaRegistry registry;
    private final TenantKnowledgeSchemaApprovalStore store;
    private final Clock clock;
    private final KnowledgeSchemaApprovalPolicy policy;

    public KnowledgeSchemaApprovalService(TenantKnowledgeSchemaRegistry registry,
            TenantKnowledgeSchemaApprovalStore store, Clock clock, KnowledgeSchemaApprovalPolicy policy) {
        this.registry = java.util.Objects.requireNonNull(registry, "registry");
        this.store = java.util.Objects.requireNonNull(store, "store");
        this.clock = java.util.Objects.requireNonNull(clock, "clock");
        this.policy = java.util.Objects.requireNonNull(policy, "policy");
    }

    public KnowledgeSchemaApprovalRequest request(String tenantId, String schemaId, String version,
            String actor, String reason, Instant expiresAt) {
        String tenant = required(tenantId, "tenantId");
        String id = required(schemaId, "schemaId");
        String revision = required(version, "version");
        String requester = required(actor, "actor");
        String why = required(reason, "reason");
        Instant now = clock.instant();
        if (expiresAt == null || !expiresAt.isAfter(now)) {
            throw new RagException("approval expiry must be in the future");
        }
        if (expiresAt.isAfter(now.plus(policy.maximumRequestLifetime()))) {
            throw new RagException("approval expiry exceeds the configured maximum request lifetime");
        }
        KnowledgeSchema schema = registry.find(tenant, id, revision)
                .orElseThrow(() -> new RagException("schema version is not registered for this tenant"));
        KnowledgeSchemaApprovalRequest request = new KnowledgeSchemaApprovalRequest(
                UUID.randomUUID().toString(), tenant, id, revision, KnowledgeSchemaFingerprint.sha256(schema),
                requester, why, policy.requiredApprovals(), now, expiresAt,
                KnowledgeSchemaApprovalRequest.Status.PENDING, List.of());
        store.create(request);
        return request;
    }

    public KnowledgeSchemaApprovalRequest decide(String tenantId, String requestId, String actor,
            KnowledgeSchemaApprovalDecision.Outcome outcome, String reason) {
        return store.decide(required(tenantId, "tenantId"), required(requestId, "requestId"),
                required(actor, "actor"), outcome, required(reason, "reason"), clock.instant());
    }

    public KnowledgeSchemaApprovalRequest revoke(String tenantId, String requestId, String actor, String reason) {
        return store.revoke(required(tenantId, "tenantId"), required(requestId, "requestId"),
                required(actor, "actor"), required(reason, "reason"), clock.instant());
    }

    public KnowledgeSchemaApprovalRequest expire(String tenantId, String requestId) {
        return store.expire(required(tenantId, "tenantId"), required(requestId, "requestId"), clock.instant());
    }

    public Optional<KnowledgeSchemaApprovalRequest> find(String tenantId, String requestId) {
        return store.find(required(tenantId, "tenantId"), required(requestId, "requestId"));
    }

    public List<KnowledgeSchemaApprovalRequest> list(String tenantId, int limit) {
        return store.list(required(tenantId, "tenantId"), limit);
    }

    public List<KnowledgeSchemaApprovalEvent> history(String tenantId, String requestId, int limit) {
        return store.history(required(tenantId, "tenantId"), required(requestId, "requestId"), limit);
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank() || value.length() > 1000) throw new RagException(field + " is required");
        return value.strip();
    }
}
