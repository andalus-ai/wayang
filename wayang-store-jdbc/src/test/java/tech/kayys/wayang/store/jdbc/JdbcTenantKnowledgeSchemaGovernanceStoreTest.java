package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.rag.KnowledgeSchema;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalDecision;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalEvent;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalPolicy;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalRequest;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalService;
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

    @Test
    void approvedPublicationConsumesRequestAndWritesBothAuditTrailsAtomically() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        var registry = new JdbcKnowledgeSchemaRegistry(dataSource);
        var governance = new JdbcTenantKnowledgeSchemaGovernanceStore(dataSource);
        var approvalStore = new JdbcTenantKnowledgeSchemaApprovalStore(dataSource);
        var approvals = new KnowledgeSchemaApprovalService(registry, approvalStore,
                Clock.fixed(Instant.parse("2026-12-06T00:00:00Z"), ZoneOffset.UTC),
                KnowledgeSchemaApprovalPolicy.secureDefaults());
        String tenant = "approved-publish-" + UUID.randomUUID();
        registry.register(tenant, schema("1.0", Set.of("Organization")));
        registry.register(tenant, schema("1.1", Set.of("Organization", "Person")));

        var request = approvals.request(tenant, "acme.graph", "1.0", "requester",
                "publish first schema", Instant.parse("2026-12-08T00:00:00Z"));
        approvals.decide(tenant, request.requestId(), "reviewer-a",
                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "reviewed");
        var approved = approvals.decide(tenant, request.requestId(), "reviewer-b",
                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "reviewed");
        var publication = new KnowledgeSchemaPublication(tenant, "acme.graph", "1.0", null,
                "publisher", "approved publication", Instant.parse("2026-12-06T01:00:00Z"));

        governance.publishApproved(publication, approved);
        var publishedRequest = approvalStore.find(tenant, request.requestId()).orElseThrow();
        assertEquals(KnowledgeSchemaApprovalRequest.Status.PUBLISHED, publishedRequest.status());
        assertEquals(publication, governance.publication(tenant, "acme.graph", "1.0").orElseThrow());
        assertEquals(4, approvalStore.history(tenant, request.requestId(), 20).size());
        assertEquals(KnowledgeSchemaApprovalEvent.Type.PUBLISHED,
                approvalStore.history(tenant, request.requestId(), 20).get(3).type());
        assertEquals(1, governance.history(tenant, "acme.graph", 20).size());

        // A retry using the persisted PUBLISHED snapshot is idempotent and does not duplicate events.
        governance.publishApproved(publication, publishedRequest);
        assertEquals(4, approvalStore.history(tenant, request.requestId(), 20).size());
        assertEquals(1, governance.history(tenant, "acme.graph", 20).size());

        var secondRequest = approvals.request(tenant, "acme.graph", "1.1", "requester-2",
                "publish additive schema", Instant.parse("2026-12-08T00:00:00Z"));
        approvals.decide(tenant, secondRequest.requestId(), "reviewer-c",
                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "reviewed");
        var secondApproved = approvals.decide(tenant, secondRequest.requestId(), "reviewer-d",
                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "reviewed");
        var invalidBase = new KnowledgeSchemaPublication(tenant, "acme.graph", "1.1", "missing",
                "publisher-2", "invalid base", Instant.parse("2026-12-06T02:00:00Z"));
        assertThrows(RagException.class, () -> governance.publishApproved(invalidBase, secondApproved));
        assertEquals(KnowledgeSchemaApprovalRequest.Status.APPROVED,
                approvalStore.find(tenant, secondRequest.requestId()).orElseThrow().status());
        assertTrue(governance.publication(tenant, "acme.graph", "1.1").isEmpty());

        var validSecond = new KnowledgeSchemaPublication(tenant, "acme.graph", "1.1", "1.0",
                "publisher-2", "add Person", Instant.parse("2026-12-06T02:01:00Z"));
        governance.publishApproved(validSecond, secondApproved);
        assertEquals(KnowledgeSchemaApprovalRequest.Status.PUBLISHED,
                approvalStore.find(tenant, secondRequest.requestId()).orElseThrow().status());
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
