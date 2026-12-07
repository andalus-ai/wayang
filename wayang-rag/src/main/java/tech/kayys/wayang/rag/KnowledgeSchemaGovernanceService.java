package tech.kayys.wayang.rag;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

/**
 * Validates exact tenant-owned schema versions before publication and delegates
 * atomic publication/activation transitions to a governance store.
 */
public final class KnowledgeSchemaGovernanceService {

    private final TenantKnowledgeSchemaRegistry registry;
    private final TenantKnowledgeSchemaGovernanceStore store;
    private final Clock clock;
    private final KnowledgeSchemaGovernancePolicy policy;

    public KnowledgeSchemaGovernanceService(TenantKnowledgeSchemaRegistry registry,
            TenantKnowledgeSchemaGovernanceStore store, Clock clock) {
        this(registry, store, clock, KnowledgeSchemaGovernancePolicy.secureDefaults());
    }

    public KnowledgeSchemaGovernanceService(TenantKnowledgeSchemaRegistry registry,
            TenantKnowledgeSchemaGovernanceStore store, Clock clock, KnowledgeSchemaGovernancePolicy policy) {
        this.registry = java.util.Objects.requireNonNull(registry, "registry");
        this.store = java.util.Objects.requireNonNull(store, "store");
        this.clock = java.util.Objects.requireNonNull(clock, "clock");
        this.policy = java.util.Objects.requireNonNull(policy, "policy");
    }

    /** Registers an immutable version in the authenticated tenant namespace. */
    public void register(String tenantId, KnowledgeSchema schema) {
        registry.register(required(tenantId, "tenantId"), java.util.Objects.requireNonNull(schema, "schema"));
    }

    /** Lists exact registered versions for one tenant and schema. */
    public List<KnowledgeSchema> versions(String tenantId, String schemaId) {
        return registry.versions(required(tenantId, "tenantId"), required(schemaId, "schemaId"));
    }

    /** Resolves an exact registered version; no latest-version fallback is provided. */
    public Optional<KnowledgeSchema> schema(String tenantId, String schemaId, String version) {
        return registry.find(required(tenantId, "tenantId"), required(schemaId, "schemaId"), required(version, "version"));
    }

    /**
     * Trusted bootstrap compatibility path only. Authenticated user-initiated publication
     * must use {@link #publishApproved(String, String, String, String, String, String, KnowledgeSchemaApprovalRequest)}.
     */
    @Deprecated(forRemoval = false)
    public KnowledgeSchemaPublication publish(String tenantId, String schemaId, String version,
            String compatibilityBaseVersion, String actor, String reason) {
        String tenant = required(tenantId, "tenantId");
        String id = required(schemaId, "schemaId");
        String revision = required(version, "version");
        String by = required(actor, "actor");
        String why = required(reason, "reason");
        KnowledgeSchema schema = registry.find(tenant, id, revision)
                .orElseThrow(() -> new RagException("schema version is not registered for this tenant"));
        List<KnowledgeSchemaPublication> published = store.publications(tenant, id);
        String base = compatibilityBaseVersion == null || compatibilityBaseVersion.isBlank()
                ? null : required(compatibilityBaseVersion, "compatibilityBaseVersion");
        Optional<KnowledgeSchemaPublication> existing = store.publication(tenant, id, revision);
        if (existing.isPresent()) {
            KnowledgeSchemaPublication previousPublication = existing.get();
            if (!java.util.Objects.equals(previousPublication.compatibilityBaseVersion(), base)
                    || !previousPublication.publishedBy().equals(by)
                    || !previousPublication.reason().equals(why)) {
                throw new RagException("schema publication is immutable and already exists");
            }
            return previousPublication;
        }
        if (base == null) {
            if (!published.isEmpty()) throw new RagException("subsequent publication requires an explicit compatibility base version");
        } else {
            if (base.equals(revision)) throw new RagException("compatibility base must differ from candidate version");
            if (store.publication(tenant, id, base).isEmpty()) {
                throw new RagException("compatibility base version must already be published for this tenant");
            }
            KnowledgeSchema previous = registry.find(tenant, id, base)
                    .orElseThrow(() -> new RagException("published compatibility base is missing from schema registry"));
            KnowledgeSchemaCompatibilityResult compatibility = KnowledgeSchemaCompatibility.check(previous, schema);
            if (!compatibility.compatible()) {
                throw new RagException("schema publication rejected: " + String.join("; ", compatibility.breakingChanges()));
            }
        }
        KnowledgeSchemaPublication publication = new KnowledgeSchemaPublication(tenant, id, revision,
                base, by, why, clock.instant());
        store.publish(publication);
        return publication;
    }

    /**
     * Publishes only with an approved, exact-version request. The persistence adapter
     * rechecks and consumes the request atomically with publication.
     */
    public KnowledgeSchemaPublication publishApproved(String tenantId, String schemaId, String version,
            String compatibilityBaseVersion, String actor, String reason,
            KnowledgeSchemaApprovalRequest approval) {
        String tenant = required(tenantId, "tenantId");
        String id = required(schemaId, "schemaId");
        String revision = required(version, "version");
        String by = required(actor, "actor");
        String why = required(reason, "reason");
        if (approval == null || (approval.status() != KnowledgeSchemaApprovalRequest.Status.APPROVED
                && approval.status() != KnowledgeSchemaApprovalRequest.Status.PUBLISHED)) {
            throw new RagException("an approved schema request is required for publication");
        }
        if (!approval.tenantId().equals(tenant) || !approval.schemaId().equals(id)
                || !approval.schemaVersion().equals(revision)) {
            throw new RagException("approval request does not match the exact tenant schema version");
        }
        KnowledgeSchema schema = registry.find(tenant, id, revision)
                .orElseThrow(() -> new RagException("schema version is not registered for this tenant"));
        String digest = KnowledgeSchemaFingerprint.sha256(schema);
        if (!digest.equals(approval.schemaDigest())) {
            throw new RagException("approval digest does not match the registered schema content");
        }
        if (approval.requestedBy().equals(by)
                || approval.decisions().stream().anyMatch(decision -> decision.actor().equals(by))) {
            throw new RagException("separation of duties: requester or approver cannot publish the approved schema");
        }
        String base = compatibilityBaseVersion == null || compatibilityBaseVersion.isBlank()
                ? null : required(compatibilityBaseVersion, "compatibilityBaseVersion");
        Optional<KnowledgeSchemaPublication> existing = store.publication(tenant, id, revision);
        if (existing.isPresent()) {
            KnowledgeSchemaPublication previous = existing.get();
            if (approval.status() != KnowledgeSchemaApprovalRequest.Status.PUBLISHED
                    || !java.util.Objects.equals(previous.compatibilityBaseVersion(), base)
                    || !previous.publishedBy().equals(by) || !previous.reason().equals(why)) {
                throw new RagException("schema publication is immutable and approval request cannot be reused");
            }
            return previous;
        }
        List<KnowledgeSchemaPublication> published = store.publications(tenant, id);
        validateCompatibility(tenant, id, revision, schema, published, base);
        KnowledgeSchemaPublication publication = new KnowledgeSchemaPublication(tenant, id, revision,
                base, by, why, clock.instant());
        store.publishApproved(publication, approval);
        return store.publication(tenant, id, revision).orElse(publication);
    }

    private void validateCompatibility(String tenant, String id, String revision, KnowledgeSchema schema,
            List<KnowledgeSchemaPublication> published, String base) {
        if (base == null) {
            if (!published.isEmpty()) throw new RagException("subsequent publication requires an explicit compatibility base version");
            return;
        }
        if (base.equals(revision)) throw new RagException("compatibility base must differ from candidate version");
        if (store.publication(tenant, id, base).isEmpty()) {
            throw new RagException("compatibility base version must already be published for this tenant");
        }
        KnowledgeSchema previous = registry.find(tenant, id, base)
                .orElseThrow(() -> new RagException("published compatibility base is missing from schema registry"));
        KnowledgeSchemaCompatibilityResult compatibility = KnowledgeSchemaCompatibility.check(previous, schema);
        if (!compatibility.compatible()) {
            throw new RagException("schema publication rejected: " + String.join("; ", compatibility.breakingChanges()));
        }
    }

    public KnowledgeSchemaActivationState activate(String tenantId, String schemaId, String version,
            long expectedGeneration, String actor, String reason) {
        String tenant = required(tenantId, "tenantId");
        String id = required(schemaId, "schemaId");
        String revision = required(version, "version");
        String by = required(actor, "actor");
        requireIndependentActor(tenant, id, revision, by);
        return store.activate(tenant, id, revision, expectedGeneration, by,
                required(reason, "reason"), clock.instant());
    }

    public KnowledgeSchemaActivationState deactivate(String tenantId, String schemaId,
            long expectedGeneration, String actor, String reason) {
        String tenant = required(tenantId, "tenantId");
        String id = required(schemaId, "schemaId");
        String by = required(actor, "actor");
        KnowledgeSchemaActivationState state = store.activationState(tenant, id);
        if (state.activeVersion() != null) {
            requireIndependentActor(tenant, id, state.activeVersion(), by);
        }
        return store.deactivate(tenant, id, expectedGeneration, by, required(reason, "reason"), clock.instant());
    }

    private void requireIndependentActor(String tenant, String schemaId, String version, String actor) {
        if (!policy.requireDistinctPublisherAndActivator()) return;
        KnowledgeSchemaPublication publication = store.publication(tenant, schemaId, version)
                .orElseThrow(() -> new RagException("only a published schema version can be activated"));
        if (publication.publishedBy().equals(actor)) {
            throw new RagException("separation of duties: publisher cannot activate or deactivate the same schema version");
        }
    }

    public Optional<KnowledgeSchemaPublication> publication(String tenantId, String schemaId, String version) {
        return store.publication(required(tenantId, "tenantId"), required(schemaId, "schemaId"), required(version, "version"));
    }

    public List<KnowledgeSchemaPublication> publications(String tenantId, String schemaId) {
        return store.publications(required(tenantId, "tenantId"), required(schemaId, "schemaId"));
    }

    public KnowledgeSchemaActivationState activationState(String tenantId, String schemaId) {
        return store.activationState(required(tenantId, "tenantId"), required(schemaId, "schemaId"));
    }

    public List<KnowledgeSchemaGovernanceEvent> history(String tenantId, String schemaId, int limit) {
        return store.history(required(tenantId, "tenantId"), required(schemaId, "schemaId"), limit);
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank() || value.length() > 1000) throw new RagException(field + " is required");
        return value.strip();
    }
}
