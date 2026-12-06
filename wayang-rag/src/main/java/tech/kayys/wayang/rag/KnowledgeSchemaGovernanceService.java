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
    private final Clock clock;\n    private final KnowledgeSchemaGovernancePolicy policy;

    public KnowledgeSchemaGovernanceService(TenantKnowledgeSchemaRegistry registry,
            TenantKnowledgeSchemaGovernanceStore store, Clock clock) {
        this.registry = java.util.Objects.requireNonNull(registry, "registry");
        this.store = java.util.Objects.requireNonNull(store, "store");
        this.clock = java.util.Objects.requireNonNull(clock, "clock");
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
     * Publishes an exact registered version. The first publication has no base;
     * subsequent publications must name an explicit published version to compare.
     */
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

    public KnowledgeSchemaActivationState activate(String tenantId, String schemaId, String version,
            long expectedGeneration, String actor, String reason) {
        return store.activate(required(tenantId, "tenantId"), required(schemaId, "schemaId"),
                required(version, "version"), expectedGeneration, required(actor, "actor"),
                required(reason, "reason"), clock.instant());
    }

    public KnowledgeSchemaActivationState deactivate(String tenantId, String schemaId,
            long expectedGeneration, String actor, String reason) {
        return store.deactivate(required(tenantId, "tenantId"), required(schemaId, "schemaId"),
                expectedGeneration, required(actor, "actor"), required(reason, "reason"), clock.instant());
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
