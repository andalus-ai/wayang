package tech.kayys.wayang.rag;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.HashSet;
import java.util.Set;

/** Bounded process-local governance store for tests and development; not durable or distributed. */
public final class InMemoryTenantKnowledgeSchemaGovernanceStore implements TenantKnowledgeSchemaGovernanceStore {

    private final int maxPublications;
    private final int maxEventsPerSchema;
    private final Map<Key, KnowledgeSchemaPublication> publications = new HashMap<>();
    private final Map<Key, KnowledgeSchemaActivationState> states = new HashMap<>();
    private final Map<Key, List<KnowledgeSchemaGovernanceEvent>> events = new HashMap<>();
    private final Set<String> consumedApprovalRequests = new HashSet<>();

    public InMemoryTenantKnowledgeSchemaGovernanceStore() {
        this(10_000, 500);
    }

    public InMemoryTenantKnowledgeSchemaGovernanceStore(int maxPublications, int maxEventsPerSchema) {
        if (maxPublications < 1 || maxEventsPerSchema < 1) {
            throw new RagException("governance store bounds must be positive");
        }
        this.maxPublications = maxPublications;
        this.maxEventsPerSchema = maxEventsPerSchema;
    }

    @Override
    public synchronized void publish(KnowledgeSchemaPublication publication) {
        if (publication == null) throw new RagException("publication is required");
        Key key = new Key(publication.tenantId(), publication.schemaId(), publication.version());
        KnowledgeSchemaPublication existing = publications.get(key);
        if (existing != null) {
            if (!existing.equals(publication)) throw new RagException("schema publication is immutable");
            return;
        }
        boolean hasPublishedVersion = publications.keySet().stream()
                .anyMatch(candidate -> candidate.tenant.equals(key.tenant) && candidate.schema.equals(key.schema));
        if (publication.compatibilityBaseVersion() == null) {
            if (hasPublishedVersion) throw new RagException("first publication already exists; an explicit compatibility base is required");
        } else {
            if (publication.compatibilityBaseVersion().equals(publication.version())
                    || !publications.containsKey(new Key(key.tenant, key.schema, publication.compatibilityBaseVersion()))) {
                throw new RagException("compatibility base must already be published in the same tenant and schema");
            }
        }
        if (publications.size() >= maxPublications) throw new RagException("governance publication capacity exceeded");
        KnowledgeSchemaGovernanceEvent event = new KnowledgeSchemaGovernanceEvent(publication.tenantId(), publication.schemaId(),
                KnowledgeSchemaGovernanceEvent.Type.PUBLISHED, publication.version(), null, 0,
                publication.publishedBy(), publication.reason(), publication.publishedAt());
        publications.put(key, publication);
        append(event);
    }

    @Override
    public synchronized void publishApproved(KnowledgeSchemaPublication publication,
            KnowledgeSchemaApprovalRequest approval) {
        if (publication == null || approval == null) throw new RagException("publication and approval are required");
        if (!publication.tenantId().equals(approval.tenantId())
                || !publication.schemaId().equals(approval.schemaId())
                || !publication.version().equals(approval.schemaVersion())) {
            throw new RagException("approval request does not match the exact publication");
        }
        if (approval.status() != KnowledgeSchemaApprovalRequest.Status.APPROVED
                && approval.status() != KnowledgeSchemaApprovalRequest.Status.PUBLISHED) {
            throw new RagException("approval request must be approved before publication");
        }
        if (approval.approvalCount() < approval.requiredApprovals()
                || approval.decisions().stream().anyMatch(d -> d.outcome() != KnowledgeSchemaApprovalDecision.Outcome.APPROVE)) {
            throw new RagException("approval quorum is not satisfied");
        }
        if (approval.requestedBy().equals(publication.publishedBy())
                || approval.decisions().stream().anyMatch(d -> d.actor().equals(publication.publishedBy()))) {
            throw new RagException("requester or approver cannot publish the approved schema");
        }
        Key key = new Key(publication.tenantId(), publication.schemaId(), publication.version());
        String requestKey = approval.tenantId() + "|" + approval.requestId();
        if (consumedApprovalRequests.contains(requestKey)) {
            if (approval.status() == KnowledgeSchemaApprovalRequest.Status.PUBLISHED
                    && publication.equals(publications.get(key))) return;
            throw new RagException("approval request has already been consumed");
        }
        publish(publication);
        consumedApprovalRequests.add(requestKey);
    }

    @Override
    public synchronized KnowledgeSchemaActivationState activate(String tenantId, String schemaId, String version,
            long expectedGeneration, String actor, String reason, Instant at) {
        Key key = key(tenantId, schemaId, version);
        if (!publications.containsKey(key)) throw new RagException("only a published schema version can be activated");
        Key scope = key(tenantId, schemaId, null);
        String by = required(actor, "actor");
        String why = required(reason, "reason");
        Instant time = required(at);
        KnowledgeSchemaActivationState current = states.getOrDefault(scope, KnowledgeSchemaActivationState.empty());
        checkGeneration(current, expectedGeneration);
        if (version.equals(current.activeVersion())) return current;
        long nextGeneration = current.generation() + 1;
        KnowledgeSchemaActivationState next = new KnowledgeSchemaActivationState(version, nextGeneration);
        KnowledgeSchemaGovernanceEvent event = new KnowledgeSchemaGovernanceEvent(scope.tenant, scope.schema,
                KnowledgeSchemaGovernanceEvent.Type.ACTIVATED, version, current.activeVersion(),
                nextGeneration, by, why, time);
        states.put(scope, next);
        append(event);
        return next;
    }

    @Override
    public synchronized KnowledgeSchemaActivationState deactivate(String tenantId, String schemaId,
            long expectedGeneration, String actor, String reason, Instant at) {
        Key scope = key(tenantId, schemaId, null);
        String by = required(actor, "actor");
        String why = required(reason, "reason");
        Instant time = required(at);
        KnowledgeSchemaActivationState current = states.getOrDefault(scope, KnowledgeSchemaActivationState.empty());
        checkGeneration(current, expectedGeneration);
        if (current.activeVersion() == null) return current;
        long nextGeneration = current.generation() + 1;
        KnowledgeSchemaActivationState next = new KnowledgeSchemaActivationState(null, nextGeneration);
        KnowledgeSchemaGovernanceEvent event = new KnowledgeSchemaGovernanceEvent(scope.tenant, scope.schema,
                KnowledgeSchemaGovernanceEvent.Type.DEACTIVATED, null, current.activeVersion(),
                nextGeneration, by, why, time);
        states.put(scope, next);
        append(event);
        return next;
    }

    @Override
    public synchronized Optional<KnowledgeSchemaPublication> publication(String tenantId, String schemaId, String version) {
        return Optional.ofNullable(publications.get(key(tenantId, schemaId, version)));
    }

    @Override
    public synchronized List<KnowledgeSchemaPublication> publications(String tenantId, String schemaId) {
        String tenant = required(tenantId, "tenantId");
        String schema = required(schemaId, "schemaId");
        return publications.entrySet().stream()
                .filter(e -> e.getKey().tenant.equals(tenant) && e.getKey().schema.equals(schema))
                .map(Map.Entry::getValue)
                .sorted(Comparator.comparing(KnowledgeSchemaPublication::publishedAt).thenComparing(KnowledgeSchemaPublication::version))
                .toList();
    }

    @Override
    public synchronized KnowledgeSchemaActivationState activationState(String tenantId, String schemaId) {
        return states.getOrDefault(key(tenantId, schemaId, null), KnowledgeSchemaActivationState.empty());
    }

    @Override
    public synchronized List<KnowledgeSchemaGovernanceEvent> history(String tenantId, String schemaId, int limit) {
        if (limit < 1 || limit > 500) throw new RagException("history limit must be between 1 and 500");
        List<KnowledgeSchemaGovernanceEvent> newestFirst = new ArrayList<>(
                events.getOrDefault(key(tenantId, schemaId, null), List.of()));
        Collections.reverse(newestFirst);
        newestFirst.sort(Comparator.comparing(KnowledgeSchemaGovernanceEvent::occurredAt).reversed());
        return newestFirst.stream().limit(limit).toList();
    }

    private void append(KnowledgeSchemaGovernanceEvent event) {
        Key scope = key(event.tenantId(), event.schemaId(), null);
        List<KnowledgeSchemaGovernanceEvent> current = new ArrayList<>(events.getOrDefault(scope, List.of()));
        current.add(event);
        if (current.size() > maxEventsPerSchema) current.remove(0);
        events.put(scope, List.copyOf(current));
    }

    private static void checkGeneration(KnowledgeSchemaActivationState current, long expected) {
        if (current.generation() != expected) throw new RagException("schema activation changed concurrently; refresh and retry");
    }

    private static Key key(String tenant, String schema, String version) {
        return new Key(required(tenant, "tenantId"), required(schema, "schemaId"), version);
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank() || value.length() > 1000) throw new RagException(field + " is required");
        return value.strip();
    }

    private static Instant required(Instant value) {
        if (value == null) throw new RagException("event time is required");
        return value;
    }

    private record Key(String tenant, String schema, String version) { }
}
