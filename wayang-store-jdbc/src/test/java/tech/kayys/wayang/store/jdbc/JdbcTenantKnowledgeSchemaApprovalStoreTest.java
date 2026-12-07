package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.rag.KnowledgeSchema;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalDecision;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalEvent;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalRequest;
import tech.kayys.wayang.rag.KnowledgeSchemaFingerprint;
import tech.kayys.wayang.rag.RagException;
import tech.kayys.wayang.rag.RelationshipTypeDefinition;

/** PostgreSQL integration tests; enabled by WAYANG_TEST_JDBC_URL. */
class JdbcTenantKnowledgeSchemaApprovalStoreTest {
    private static final Instant CREATED = Instant.parse("2026-12-07T08:00:00Z");

    @Test
    void persistsExactSchemaBoundRequestDecisionsAndAuditAcrossInstances() throws Exception {
        var dataSource = dataSource();
        if (dataSource == null) return;
        JdbcSchema.apply(dataSource);
        var registry = new JdbcKnowledgeSchemaRegistry(dataSource);
        var schema = schema("1.0");
        String tenant = "approval-" + UUID.randomUUID();
        registry.register(tenant, schema);

        var request = request(tenant, "request-1", schema, "author", 2);
        var first = new JdbcTenantKnowledgeSchemaApprovalStore(dataSource);
        first.create(request);
        first.create(request); // immutable duplicate is idempotent

        var restarted = new JdbcTenantKnowledgeSchemaApprovalStore(dataSource);
        assertEquals(request, restarted.find(tenant, request.requestId()).orElseThrow());
        assertEquals(KnowledgeSchemaFingerprint.sha256(schema), storedSchemaDigest(dataSource, tenant));

        var pending = restarted.decide(tenant, request.requestId(), "reviewer-a",
                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "first approval", CREATED.plusSeconds(1));
        assertEquals(KnowledgeSchemaApprovalRequest.Status.PENDING, pending.status());
        var approved = restarted.decide(tenant, request.requestId(), "reviewer-b",
                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "second approval", CREATED.plusSeconds(2));
        assertEquals(KnowledgeSchemaApprovalRequest.Status.APPROVED, approved.status());
        assertEquals(2, approved.approvalCount());
        first.create(request); // replaying the original create must not reset a progressed request
        assertEquals(KnowledgeSchemaApprovalRequest.Status.APPROVED,
                first.find(tenant, request.requestId()).orElseThrow().status());

        // A retried identical decision is idempotent, including after quorum has been reached.
        var replay = restarted.decide(tenant, request.requestId(), "reviewer-b",
                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "second approval", CREATED.plusSeconds(2));
        assertEquals(KnowledgeSchemaApprovalRequest.Status.APPROVED, replay.status());
        assertEquals(3, restarted.history(tenant, request.requestId(), 20).size());
        assertEquals(KnowledgeSchemaApprovalEvent.Type.DECISION_RECORDED,
                restarted.history(tenant, request.requestId(), 20).get(2).type());

        var revoked = restarted.revoke(tenant, request.requestId(), "governor", "withdraw approval",
                CREATED.plusSeconds(3));
        assertEquals(KnowledgeSchemaApprovalRequest.Status.REVOKED, revoked.status());
        assertEquals(KnowledgeSchemaApprovalEvent.Type.REVOKED,
                first.history(tenant, request.requestId(), 20).get(3).type());
    }

    @Test
    void rejectsCreationOfPreApprovedOrPreDecidedRequests() throws Exception {
        var dataSource = dataSource();
        if (dataSource == null) return;
        JdbcSchema.apply(dataSource);
        var registry = new JdbcKnowledgeSchemaRegistry(dataSource);
        var schema = schema("1.0");
        String tenant = "approval-state-" + UUID.randomUUID();
        registry.register(tenant, schema);
        var pending = request(tenant, "forged-state", schema, "author", 1);
        var forged = new KnowledgeSchemaApprovalRequest(pending.requestId(), pending.tenantId(), pending.schemaId(),
                pending.schemaVersion(), pending.schemaDigest(), pending.requestedBy(), pending.reason(),
                pending.requiredApprovals(), pending.createdAt(), pending.expiresAt(),
                KnowledgeSchemaApprovalRequest.Status.APPROVED, java.util.List.of());

        assertThrows(RagException.class,
                () -> new JdbcTenantKnowledgeSchemaApprovalStore(dataSource).create(forged));
        assertTrue(new JdbcTenantKnowledgeSchemaApprovalStore(dataSource)
                .find(tenant, pending.requestId()).isEmpty());
    }

    @Test
    void rejectsApprovalRequestsWhoseDigestDoesNotMatchTheRegisteredVersion() throws Exception {
        var dataSource = dataSource();
        if (dataSource == null) return;
        JdbcSchema.apply(dataSource);
        var registry = new JdbcKnowledgeSchemaRegistry(dataSource);
        var schema = schema("1.0");
        String tenant = "approval-digest-" + UUID.randomUUID();
        registry.register(tenant, schema);
        var valid = request(tenant, "tampered", schema, "author", 1);
        var tampered = new KnowledgeSchemaApprovalRequest(valid.requestId(), valid.tenantId(), valid.schemaId(),
                valid.schemaVersion(), "0".repeat(64), valid.requestedBy(), valid.reason(),
                valid.requiredApprovals(), valid.createdAt(), valid.expiresAt(), valid.status(), valid.decisions());

        assertThrows(RagException.class,
                () -> new JdbcTenantKnowledgeSchemaApprovalStore(dataSource).create(tampered));
        assertTrue(new JdbcTenantKnowledgeSchemaApprovalStore(dataSource)
                .find(tenant, "tampered").isEmpty());
    }

    @Test
    void tenantIsolationAndRequesterSeparationAreEnforced() throws Exception {
        var dataSource = dataSource();
        if (dataSource == null) return;
        JdbcSchema.apply(dataSource);
        var registry = new JdbcKnowledgeSchemaRegistry(dataSource);
        var schema = schema("1.0");
        String tenant = "approval-tenant-" + UUID.randomUUID();
        registry.register(tenant, schema);
        var store = new JdbcTenantKnowledgeSchemaApprovalStore(dataSource);
        var request = request(tenant, "same-id", schema, "author", 1);
        store.create(request);

        assertTrue(store.find("other-tenant", "same-id").isEmpty());
        assertThrows(RagException.class, () -> store.decide(tenant, "same-id", "author",
                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "self approval", CREATED.plusSeconds(1)));
        assertEquals(1, store.history(tenant, "same-id", 20).size());
    }

    @Test
    void concurrentApproversCannotOverrunQuorumOrRecordDuplicateActors() throws Exception {
        var dataSource = dataSource();
        if (dataSource == null) return;
        JdbcSchema.apply(dataSource);
        var registry = new JdbcKnowledgeSchemaRegistry(dataSource);
        var schema = schema("1.0");
        String tenant = "approval-concurrent-" + UUID.randomUUID();
        registry.register(tenant, schema);
        var store = new JdbcTenantKnowledgeSchemaApprovalStore(dataSource);
        var request = request(tenant, "concurrent", schema, "author", 2);
        store.create(request);

        try (var executor = Executors.newFixedThreadPool(3)) {
            var tasks = java.util.List.of("reviewer-a", "reviewer-b", "reviewer-c").stream()
                    .<Callable<Boolean>>map(actor -> () -> {
                        try {
                            new JdbcTenantKnowledgeSchemaApprovalStore(dataSource).decide(tenant, "concurrent", actor,
                                    KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "approve", CREATED.plusSeconds(5));
                            return true;
                        } catch (RagException expectedAfterQuorum) {
                            return false;
                        }
                    }).toList();
            var results = executor.invokeAll(tasks);
            long successful = 0;
            for (var result : results) if (result.get()) successful++;
            assertEquals(2, successful);
        }

        var finalState = store.find(tenant, "concurrent").orElseThrow();
        assertEquals(KnowledgeSchemaApprovalRequest.Status.APPROVED, finalState.status());
        assertEquals(2, finalState.approvalCount());
        assertEquals(3, store.history(tenant, "concurrent", 20).size());
    }

    @Test
    void expiryIsPersistedWithItsAuditEvent() throws Exception {
        var dataSource = dataSource();
        if (dataSource == null) return;
        JdbcSchema.apply(dataSource);
        var registry = new JdbcKnowledgeSchemaRegistry(dataSource);
        var schema = schema("1.0");
        String tenant = "approval-expiry-" + UUID.randomUUID();
        registry.register(tenant, schema);
        var store = new JdbcTenantKnowledgeSchemaApprovalStore(dataSource);
        var request = request(tenant, "expires", schema, "author", 1);
        store.create(request);

        var expired = store.expire(tenant, request.requestId(), request.expiresAt());
        assertEquals(KnowledgeSchemaApprovalRequest.Status.EXPIRED, expired.status());
        assertEquals(KnowledgeSchemaApprovalEvent.Type.EXPIRED,
                store.history(tenant, request.requestId(), 20).get(1).type());
        assertEquals(KnowledgeSchemaApprovalRequest.Status.EXPIRED,
                new JdbcTenantKnowledgeSchemaApprovalStore(dataSource)
                        .find(tenant, request.requestId()).orElseThrow().status());
    }

    private static JdbcWaitRegistryIT.DriverManagerDataSource dataSource() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        return url == null || url.isBlank() ? null : new JdbcWaitRegistryIT.DriverManagerDataSource(url);
    }

    private static String storedSchemaDigest(javax.sql.DataSource dataSource, String tenant) throws Exception {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT content_sha256 FROM wayang_kg_schema_version WHERE tenant_id = ?")) {
            statement.setString(1, tenant);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                return rows.getString(1);
            }
        }
    }

    private static KnowledgeSchemaApprovalRequest request(String tenant, String id, KnowledgeSchema schema,
            String requester, int quorum) {
        return new KnowledgeSchemaApprovalRequest(id, tenant, schema.schemaId(), schema.version(),
                KnowledgeSchemaFingerprint.sha256(schema), requester, "integration approval", quorum,
                CREATED, CREATED.plusSeconds(3600), KnowledgeSchemaApprovalRequest.Status.PENDING, java.util.List.of());
    }

    private static KnowledgeSchema schema(String version) {
        Set<String> entities = Set.of("Organization", "Person");
        return new KnowledgeSchema("acme.graph", version, entities,
                Map.of("RELATED_TO", new RelationshipTypeDefinition("RELATED_TO", entities, entities)));
    }
}
