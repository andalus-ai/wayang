package tech.kayys.wayang.rag;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

class KnowledgeSchemaGovernanceServiceTest {

    @Test
    void exposesExactTenantScopedSchemaRegistryOperations() {
        var registry = registry();
        var service = service(registry, new InMemoryTenantKnowledgeSchemaGovernanceStore());
        var tenantASchema = schema("1.0", Set.of("Organization"));
        var tenantBSchema = schema("1.0", Set.of("Person"));

        service.register("tenant-a", tenantASchema);
        service.register("tenant-b", tenantBSchema);

        assertEquals(tenantASchema, service.schema("tenant-a", "example.graph", "1.0").orElseThrow());
        assertEquals(tenantBSchema, service.versions("tenant-b", "example.graph").get(0));
        assertTrue(service.schema("tenant-b", "example.graph", "missing").isEmpty());
        assertThrows(RagException.class, () -> service.schema(" ", "example.graph", "1.0"));
    }

    @Test
    void publishesOnlyRegisteredTenantVersionsAndRequiresExplicitCompatibleBase() {
        var registry = registry();
        var store = new InMemoryTenantKnowledgeSchemaGovernanceStore();
        var service = service(registry, store);
        var v1 = schema("1.0", Set.of("Organization"));
        var v2 = schema("1.1", Set.of("Organization", "Person"));
        registry.register("tenant-a", v1);
        registry.register("tenant-a", v2);

        var first = service.publish("tenant-a", "example.graph", "1.0", null, "admin", "initial approval");
        assertEquals("1.0", first.version());
        assertThrows(RagException.class,
                () -> service.publish("tenant-a", "example.graph", "1.1", null, "admin", "missing base"));
        assertThrows(RagException.class,
                () -> service.publish("tenant-b", "example.graph", "1.0", null, "admin", "foreign tenant"));

        var second = service.publish("tenant-a", "example.graph", "1.1", "1.0", "admin", "add Person");
        assertEquals("1.0", second.compatibilityBaseVersion());
        assertEquals(2, service.publications("tenant-a", "example.graph").size());
    }

    @Test
    void rejectsBreakingSchemaEvolution() {
        var registry = registry();
        var service = service(registry, new InMemoryTenantKnowledgeSchemaGovernanceStore());
        var v1 = schema("1.0", Set.of("Organization", "Person"));
        var v2 = schema("2.0", Set.of("Organization"));
        registry.register("tenant-a", v1);
        registry.register("tenant-a", v2);
        service.publish("tenant-a", "example.graph", "1.0", null, "admin", "initial");
        assertThrows(RagException.class,
                () -> service.publish("tenant-a", "example.graph", "2.0", "1.0", "admin", "breaking removal"));
    }

    @Test
    void activationRequiresPublicationAndUsesOptimisticGeneration() {
        var registry = registry();
        var store = new InMemoryTenantKnowledgeSchemaGovernanceStore();
        var service = service(registry, store);
        var v1 = schema("1.0", Set.of("Organization"));
        registry.register("tenant-a", v1);

        assertThrows(RagException.class,
                () -> service.activate("tenant-a", "example.graph", "1.0", 0, "admin", "activate unpublished"));
        service.publish("tenant-a", "example.graph", "1.0", null, "publisher", "initial");
        assertThrows(RagException.class,
                () -> service.activate("tenant-a", "example.graph", "1.0", 0, "publisher", "self activation"));
        var active = service.activate("tenant-a", "example.graph", "1.0", 0, "activator", "enable v1");
        assertEquals("1.0", active.activeVersion());
        assertEquals(1, active.generation());
        assertThrows(RagException.class,
                () -> service.deactivate("tenant-a", "example.graph", 0, "activator", "stale request"));
    }

    @Test
    void supportsExplicitRollbackAndDeactivationWithAuditableHistory() {
        var registry = registry();
        var service = service(registry, new InMemoryTenantKnowledgeSchemaGovernanceStore());
        var v1 = schema("1.0", Set.of("Organization"));
        var v2 = schema("1.1", Set.of("Organization", "Person"));
        registry.register("tenant-a", v1);
        registry.register("tenant-a", v2);
        service.publish("tenant-a", "example.graph", "1.0", null, "publisher", "initial");
        service.publish("tenant-a", "example.graph", "1.1", "1.0", "publisher", "add person");

        var state = service.activate("tenant-a", "example.graph", "1.0", 0, "activator", "initial activation");
        state = service.activate("tenant-a", "example.graph", "1.1", state.generation(), "activator", "promote v2");
        state = service.activate("tenant-a", "example.graph", "1.0", state.generation(), "activator", "rollback to v1");
        assertEquals("1.0", state.activeVersion());
        state = service.deactivate("tenant-a", "example.graph", state.generation(), "activator", "retire active schema");
        assertNull(state.activeVersion());

        var history = service.history("tenant-a", "example.graph", 20);
        assertEquals(6, history.size());
        assertEquals(KnowledgeSchemaGovernanceEvent.Type.DEACTIVATED, history.get(0).type());
        assertEquals("tenant-a", history.get(0).tenantId());
    }

    @Test
    void governanceStateAndHistoryAreIsolatedByTenant() {
        var registry = registry();
        var service = service(registry, new InMemoryTenantKnowledgeSchemaGovernanceStore());
        registry.register("tenant-a", schema("1.0", Set.of("Organization")));
        registry.register("tenant-b", schema("1.0", Set.of("Organization")));
        service.publish("tenant-a", "example.graph", "1.0", null, "admin-a", "publish");
        service.publish("tenant-b", "example.graph", "1.0", null, "admin-b", "publish");
        service.activate("tenant-a", "example.graph", "1.0", 0, "activator-a", "activate");
        assertEquals("1.0", service.activationState("tenant-a", "example.graph").activeVersion());
        assertNull(service.activationState("tenant-b", "example.graph").activeVersion());
        assertEquals("activator-a", service.history("tenant-a", "example.graph", 10).get(0).actor(),
                "the newest tenant-a event is activation, not publication");
        assertEquals("admin-a", service.publication("tenant-a", "example.graph", "1.0").orElseThrow().publishedBy());
        assertEquals("admin-b", service.history("tenant-b", "example.graph", 10).get(0).actor());
        assertEquals("admin-b", service.publication("tenant-b", "example.graph", "1.0").orElseThrow().publishedBy());
    }

    private static KnowledgeSchemaGovernanceService service(TenantKnowledgeSchemaRegistry registry,
            TenantKnowledgeSchemaGovernanceStore store) {
        return new KnowledgeSchemaGovernanceService(registry, store,
                Clock.fixed(Instant.parse("2026-12-05T00:00:00Z"), ZoneOffset.UTC));
    }

    private static TenantKnowledgeSchemaRegistry registry() {
        return new TenantKnowledgeSchemaRegistry() {
            private final Map<String, KnowledgeSchema> schemas = new java.util.HashMap<>();
            @Override public void register(String tenantId, KnowledgeSchema schema) {
                schemas.put(tenantId + "|" + schema.schemaId() + "|" + schema.version(), schema);
            }
            @Override public Optional<KnowledgeSchema> find(String tenantId, String schemaId, String version) {
                return Optional.ofNullable(schemas.get(tenantId + "|" + schemaId + "|" + version));
            }
            @Override public java.util.List<KnowledgeSchema> versions(String tenantId, String schemaId) {
                String tenantPrefix = tenantId + "|";
                return schemas.entrySet().stream()
                        .filter(entry -> entry.getKey().startsWith(tenantPrefix))
                        .map(Map.Entry::getValue)
                        .filter(schema -> schema.schemaId().equals(schemaId))
                        .toList();
            }
        };
    }

    private static KnowledgeSchema schema(String version, Set<String> entityTypes) {
        return new KnowledgeSchema("example.graph", version, entityTypes,
                Map.of("RELATED_TO", new RelationshipTypeDefinition("RELATED_TO", entityTypes, entityTypes)));
    }
}
