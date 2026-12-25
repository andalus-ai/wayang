package tech.kayys.wayang.rag;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Bounded process-local reference store for tests and development; not durable or distributed. */
public final class InMemoryTenantKnowledgeSchemaApprovalStore implements TenantKnowledgeSchemaApprovalStore {
    private final int capacity;
    private final Map<Key, KnowledgeSchemaApprovalRequest> requests = new HashMap<>();
    private final Map<Key, List<KnowledgeSchemaApprovalEvent>> events = new HashMap<>();

    public InMemoryTenantKnowledgeSchemaApprovalStore() {
        this(10_000);
    }

    public InMemoryTenantKnowledgeSchemaApprovalStore(int capacity) {
        if (capacity < 1) throw new RagException("approval store capacity must be positive");
        this.capacity = capacity;
    }

    @Override
    public synchronized void create(KnowledgeSchemaApprovalRequest request) {
        if (request == null) throw new RagException("approval request is required");
        if (request.status() != KnowledgeSchemaApprovalRequest.Status.PENDING || !request.decisions().isEmpty()) {
            throw new RagException("new approval requests must start pending without decisions");
        }
        Key key = new Key(request.tenantId(), request.requestId());
        KnowledgeSchemaApprovalRequest existing = requests.get(key);
        if (existing != null) {
            if (!existing.equals(request)) throw new RagException("approval request ID is immutable");
            return;
        }
        if (requests.size() >= capacity) throw new RagException("approval request capacity exceeded");
        requests.put(key, request);
        append(key, new KnowledgeSchemaApprovalEvent(request.tenantId(), request.requestId(),
                KnowledgeSchemaApprovalEvent.Type.REQUESTED, request.requestedBy(), request.reason(), null,
                request.status(), request.createdAt()));
    }

    @Override
    public synchronized Optional<KnowledgeSchemaApprovalRequest> find(String tenantId, String requestId) {
        return Optional.ofNullable(requests.get(key(tenantId, requestId)));
    }

    @Override
    public synchronized List<KnowledgeSchemaApprovalRequest> list(String tenantId, int limit) {
        if (limit < 1 || limit > 500) throw new RagException("approval request limit must be between 1 and 500");
        String tenant = required(tenantId, "tenantId");
        return requests.entrySet().stream().filter(e -> e.getKey().tenant.equals(tenant))
                .map(Map.Entry::getValue)
                .sorted(Comparator.comparing(KnowledgeSchemaApprovalRequest::createdAt).reversed())
                .limit(limit).toList();
    }

    @Override
    public synchronized KnowledgeSchemaApprovalRequest decide(String tenantId, String requestId, String actor,
            KnowledgeSchemaApprovalDecision.Outcome outcome, String reason, Instant at) {
        Key key = key(tenantId, requestId);
        KnowledgeSchemaApprovalRequest current = requiredRequest(key);
        String by = required(actor, "actor");
        if (outcome == null) throw new RagException("decision outcome is required");
        if (at == null) throw new RagException("decision time is required");
        if (by.equals(current.requestedBy())) throw new RagException("requester cannot approve or reject their own request");
        if (!current.eligibleApprovers().isEmpty() && !current.eligibleApprovers().contains(by)) {
            throw new RagException("actor is not an eligible approver under the request's pinned policy");
        }
        Optional<KnowledgeSchemaApprovalDecision> prior = current.decisions().stream()
                .filter(d -> d.actor().equals(by)).findFirst();
        if (prior.isPresent()) {
            if (prior.get().outcome() == outcome && prior.get().reason().equals(required(reason, "reason"))) return current;
            throw new RagException("an approval decision is immutable");
        }
        if (current.status() == KnowledgeSchemaApprovalRequest.Status.PENDING && !at.isBefore(current.expiresAt())) {
            KnowledgeSchemaApprovalRequest expired = replace(current, KnowledgeSchemaApprovalRequest.Status.EXPIRED, current.decisions());
            requests.put(key, expired);
            append(key, new KnowledgeSchemaApprovalEvent(expired.tenantId(), expired.requestId(),
                    KnowledgeSchemaApprovalEvent.Type.EXPIRED, "system", "approval request expired", null,
                    expired.status(), at));
            return expired;
        }
        if (current.status() != KnowledgeSchemaApprovalRequest.Status.PENDING) {
            throw new RagException("approval request is no longer pending");
        }
        KnowledgeSchemaApprovalDecision decision = new KnowledgeSchemaApprovalDecision(by, outcome, reason, at);
        List<KnowledgeSchemaApprovalDecision> decisions = new ArrayList<>(current.decisions());
        decisions.add(decision);
        KnowledgeSchemaApprovalRequest.Status status = outcome == KnowledgeSchemaApprovalDecision.Outcome.REJECT
                ? KnowledgeSchemaApprovalRequest.Status.REJECTED
                : decisions.stream().filter(d -> d.outcome() == KnowledgeSchemaApprovalDecision.Outcome.APPROVE).count()
                        >= current.requiredApprovals()
                        ? KnowledgeSchemaApprovalRequest.Status.APPROVED : KnowledgeSchemaApprovalRequest.Status.PENDING;
        KnowledgeSchemaApprovalRequest updated = replace(current, status, decisions);
        requests.put(key, updated);
        append(key, new KnowledgeSchemaApprovalEvent(updated.tenantId(), updated.requestId(),
                KnowledgeSchemaApprovalEvent.Type.DECISION_RECORDED, decision.actor(), decision.reason(),
                decision.outcome(), updated.status(), decision.decidedAt()));
        return updated;
    }

    @Override
    public synchronized KnowledgeSchemaApprovalRequest revoke(String tenantId, String requestId, String actor,
            String reason, Instant at) {
        Key key = key(tenantId, requestId);
        KnowledgeSchemaApprovalRequest current = requiredRequest(key);
        required(actor, "actor");
        required(reason, "reason");
        if (at == null) throw new RagException("revocation time is required");
        if (current.status() == KnowledgeSchemaApprovalRequest.Status.PENDING && !at.isBefore(current.expiresAt())) {
            KnowledgeSchemaApprovalRequest expired = replace(current, KnowledgeSchemaApprovalRequest.Status.EXPIRED, current.decisions());
            requests.put(key, expired);
            append(key, new KnowledgeSchemaApprovalEvent(expired.tenantId(), expired.requestId(),
                    KnowledgeSchemaApprovalEvent.Type.EXPIRED, "system", "approval request expired", null,
                    expired.status(), at));
            return expired;
        }
        if (current.status() != KnowledgeSchemaApprovalRequest.Status.PENDING
                && current.status() != KnowledgeSchemaApprovalRequest.Status.APPROVED) {
            throw new RagException("approval request cannot be revoked from its current state");
        }
        KnowledgeSchemaApprovalRequest updated = replace(current, KnowledgeSchemaApprovalRequest.Status.REVOKED, current.decisions());
        requests.put(key, updated);
        append(key, new KnowledgeSchemaApprovalEvent(updated.tenantId(), updated.requestId(),
                KnowledgeSchemaApprovalEvent.Type.REVOKED, actor, reason, null, updated.status(), at));
        return updated;
    }

    @Override
    public synchronized KnowledgeSchemaApprovalRequest expire(String tenantId, String requestId, Instant at) {
        Key key = key(tenantId, requestId);
        KnowledgeSchemaApprovalRequest current = requiredRequest(key);
        if (at == null) throw new RagException("expiry check time is required");
        if (current.status() == KnowledgeSchemaApprovalRequest.Status.PENDING && !at.isBefore(current.expiresAt())) {
            current = replace(current, KnowledgeSchemaApprovalRequest.Status.EXPIRED, current.decisions());
            requests.put(key, current);
            append(key, new KnowledgeSchemaApprovalEvent(current.tenantId(), current.requestId(),
                    KnowledgeSchemaApprovalEvent.Type.EXPIRED, "system", "approval request expired", null,
                    current.status(), at));
        }
        return current;
    }

    @Override
    public synchronized List<KnowledgeSchemaApprovalEvent> history(String tenantId, String requestId, int limit) {
        if (limit < 1 || limit > 500) throw new RagException("approval history limit must be between 1 and 500");
        Key key = key(tenantId, requestId);
        requiredRequest(key);
        return events.getOrDefault(key, List.of()).stream().limit(limit).toList();
    }

    private void append(Key key, KnowledgeSchemaApprovalEvent event) {
        List<KnowledgeSchemaApprovalEvent> current = new ArrayList<>(events.getOrDefault(key, List.of()));
        current.add(event);
        if (current.size() > 500) current.remove(0);
        events.put(key, List.copyOf(current));
    }

    private KnowledgeSchemaApprovalRequest requiredRequest(Key key) {
        KnowledgeSchemaApprovalRequest request = requests.get(key);
        if (request == null) throw new RagException("approval request was not found for this tenant");
        return request;
    }

    private static KnowledgeSchemaApprovalRequest replace(KnowledgeSchemaApprovalRequest current,
            KnowledgeSchemaApprovalRequest.Status status, List<KnowledgeSchemaApprovalDecision> decisions) {
        return new KnowledgeSchemaApprovalRequest(current.requestId(), current.tenantId(), current.schemaId(),
                current.schemaVersion(), current.schemaDigest(), current.requestedBy(), current.reason(),
                current.requiredApprovals(), current.approvalPolicyVersion(), current.approvalPolicyDigest(),
                current.eligibleApprovers(), current.createdAt(), current.expiresAt(), status, decisions);
    }

    private static Key key(String tenantId, String requestId) {
        return new Key(required(tenantId, "tenantId"), required(requestId, "requestId"));
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank() || value.length() > 1000) throw new RagException(field + " is required");
        return value.strip();
    }

    private record Key(String tenant, String requestId) { }
}
