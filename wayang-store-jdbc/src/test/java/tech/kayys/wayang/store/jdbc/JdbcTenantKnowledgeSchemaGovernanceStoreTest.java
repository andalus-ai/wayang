package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.rag.KnowledgeSchema;
import tech.kayys.wayang.rag.KnowledgeSchemaGovernanceEvent;
import tech.kayys.wayang.rag.KnowledgeSchemaPublication;
import tech.kayys.wayang.rag.RagException;
import tech.kayys.wayang.rag.RelationshipTypeDefinition;

/** PostgreSQL integration tests; enabled by WAYANG_TEST_JDBC_URL. */
class JdbcTenantKnowledgeSchemaGovernanceStoreTest {

    @Test
    void persistsPublicationActivationRollbackAndHistoryAcrossAdapterInstances() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        var registry = new JdbcKnowledgeSchemaRegistry(dataSource);
        var store = new JdbcTenantKnowledgeSchemaGovernanceStore(dataSource);
        String tenant = "governance-" + UUID.randomUUID();
        registry.register(tenant, schema("1.0", Set.of("Organization")));
        registry.register(tenant, schema("1.1", Set.of("Organization", "Person")));

        store.publish(publication(tenant, "1.0", null));
        store.publish(publication(tenant, "1.0", null)); // idempotent
        assertThrows(RagException.class, () -> store.publish(publication(tenant, "1.1", null)));
        store.publish(publication(tenant, "1.1", "1.0"));

        var state = store.activate(tenant, "acme.graph", "1.0", 0, "admin", "initial", Instant.now());
        assertEquals("1.0", state.activeVersion());
        var restarted = new JdbcTenantKnowledgeSchemaGovernanceStore(dataSource);
        state = restarted.activate(tenant, "acme.graph", "1.1", state.generation(), "admin", "promote", Instant.now());
        state = restarted.activate(tenant, "acme.graph", "1.0", state.generation(), "admin", "rollback", Instant.now());
        assertEquals("1.0", state.activeVersion());
        state = restarted.deactivate(tenant, "acme.graph", state.generation(), "admin", "retire", Instant.now());
        assertNull(state.activeVersion());
        assertEquals(6, restarted.history(tenant, "acme.graph", 20).size());
        assertEquals(KnowledgeSchemaGovernanceEvent.Type.DEACTIVATED,
                restarted.history(tenant, "acme.graph", 20).get(0).type());
    }

    @Test
    void tenantIsolationAndOptimisticConcurrencyAreEnforcedByDatabase() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        var registry = new JdbcKnowledgeSchemaRegistry(dataSource);
        var store = new JdbcTenantKnowledgeSchemaGovernanceStore(dataSource);
        String tenantA = "governance-a-" + UUID.randomUUID();
        String tenantB = "governance-b-" + UUID.randomUUID();
        registry.register(tenantA, schema("1.0", Set.of("Organization")));
        registry.register(tenantB, schema("1.0", Set.of("Organization")));
        store.publish(publication(tenantA, "1.0", null));
        store.publish(publication(tenantB, "1.0", null, "admin-b"));
        store.activate(tenantA, "acme.graph", "1.0", 0, "admin-a", "activate", Instant.now());

        assertNull(store.activationState(tenantB, "acme.graph").activeVersion());
        assertThrows(RagException.class,
                () -> store.deactivate(tenantA, "acme.graph", 0, "admin-a", "stale", Instant.now()));
        assertEquals("admin-a", store.history(tenantA, "acme.graph", 10).get(0).actor());
        assertEquals("admin-b", store.history(tenantB, "acme.graph", 10).get(0).actor());
    }

    private static KnowledgeSchemaPublication publication(String tenant, String version, String base) {
        return publication(tenant, version, base, "integration-admin");
    }

    private static KnowledgeSchemaPublication publication(
            String tenant, String version, String base, String publishedBy) {
        return new KnowledgeSchemaPublication(tenant, "acme.graph", version, base,
                publishedBy, "integration test", Instant.ofEpochMilli(1_800_000_000_000L));
    }

    private static KnowledgeSchema schema(String version, Set<String> entities) {
        return new KnowledgeSchema("acme.graph", version, entities,
                Map.of("RELATED_TO", new RelationshipTypeDefinition("RELATED_TO", entities, entities)));
    }
}
