package tech.kayys.wayang.rag;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Bounded process-local reference policy store for tests and development only. */
public final class InMemoryTenantKnowledgeSchemaApprovalPolicyStore implements TenantKnowledgeSchemaApprovalPolicyStore {
    private final int capacity;
    private final Map<String, List<KnowledgeSchemaApprovalPolicyVersion>> versions = new HashMap<>();
    private final Map<String, Integer> active = new HashMap<>();

    public InMemoryTenantKnowledgeSchemaApprovalPolicyStore() { this(10_000); }

    public InMemoryTenantKnowledgeSchemaApprovalPolicyStore(int capacity) {
        if (capacity < 1) throw new RagException("policy store capacity must be positive");
        this.capacity = capacity;
    }

    @Override
    public synchronized KnowledgeSchemaApprovalPolicyVersion activeOrCreateDefault(String tenantId,
            KnowledgeSchemaApprovalPolicy defaults, String actor, Instant at) {
        String tenant = required(tenantId, "tenantId");
        Integer current = active.get(tenant);
        if (current != null) return find(tenant, current).orElseThrow();
        return createNext(tenant, defaults, Set.of(), actor, "Initial tenant approval policy", at);
    }

    @Override
    public synchronized KnowledgeSchemaApprovalPolicyVersion createNext(String tenantId,
            KnowledgeSchemaApprovalPolicy policy, Set<String> eligibleApprovers, String actor, String reason, Instant at) {
        String tenant = required(tenantId, "tenantId");
        if (policy == null) throw new RagException("approval policy is required");
        List<KnowledgeSchemaApprovalPolicyVersion> current = versions.getOrDefault(tenant, List.of());
        if (versions.values().stream().mapToInt(List::size).sum() >= capacity) {
            throw new RagException("approval policy store capacity exceeded");
        }
        int next = current.size() + 1;
        KnowledgeSchemaApprovalPolicyVersion revision = new KnowledgeSchemaApprovalPolicyVersion(tenant, next,
                policy.requiredApprovals(), policy.maximumRequestLifetime().toSeconds(), eligibleApprovers,
                actor, reason, at);
        List<KnowledgeSchemaApprovalPolicyVersion> updated = new ArrayList<>(current);
        updated.add(revision);
        versions.put(tenant, List.copyOf(updated));
        active.put(tenant, next);
        return revision;
    }

    @Override
    public synchronized Optional<KnowledgeSchemaApprovalPolicyVersion> active(String tenantId) {
        String tenant = required(tenantId, "tenantId");
        Integer version = active.get(tenant);
        return version == null ? Optional.empty() : find(tenant, version);
    }

    @Override
    public synchronized Optional<KnowledgeSchemaApprovalPolicyVersion> find(String tenantId, int version) {
        return versions.getOrDefault(required(tenantId, "tenantId"), List.of()).stream()
                .filter(item -> item.version() == version).findFirst();
    }

    @Override
    public synchronized List<KnowledgeSchemaApprovalPolicyVersion> history(String tenantId, int limit) {
        if (limit < 1 || limit > 500) throw new RagException("policy history limit must be between 1 and 500");
        return versions.getOrDefault(required(tenantId, "tenantId"), List.of()).stream()
                .sorted(java.util.Comparator.comparingInt(KnowledgeSchemaApprovalPolicyVersion::version).reversed())
                .limit(limit).toList();
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank() || value.length() > 200) throw new RagException(field + " is required");
        return value.strip();
    }
}
