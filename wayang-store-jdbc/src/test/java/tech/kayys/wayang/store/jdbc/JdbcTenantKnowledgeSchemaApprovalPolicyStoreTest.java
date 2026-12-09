package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.rag.KnowledgeSchema;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalDecision;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalPolicy;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalService;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalRequest;
import tech.kayys.wayang.rag.RelationshipTypeDefinition;

/** PostgreSQL integration tests; enabled by WAYANG_TEST_JDBC_URL. */
class JdbcTenantKnowledgeSchemaApprovalPolicyStoreTest {
    private static final Instant NOW = Instant.parse("2026-12-08T00:00:00Z");

    @Test
    void persistsImmutableTenantPolicyRevisionsAndPinsRequestsToTheirPolicySnapshot() throws Exception {
        var dataSource = dataSource();
        if (dataSource == null) return;
        JdbcSchema.apply(dataSource);
        String tenant = "approval-policy-" + UUID.randomUUID();
        var registry = new JdbcKnowledgeSchemaRegistry(dataSource);
        var schema = new KnowledgeSchema("tenant.graph", "1.0", Set.of("Organization"),
                Map.of("RELATED_TO", new RelationshipTypeDefinition("RELATED_TO",
                        Set.of("Organization"), Set.of("Organization"))));
        registry.register(tenant, schema);

        var policies = new JdbcTenantKnowledgeSchemaApprovalPolicyStore(dataSource);
        var defaults = new KnowledgeSchemaApprovalPolicy(2, Duration.ofDays(30));
        var firstPolicy = policies.activeOrCreateDefault(tenant, defaults, "bootstrap", NOW);
        assertEquals(1, firstPolicy.version());
        assertEquals(firstPolicy, new JdbcTenantKnowledgeSchemaApprovalPolicyStore(dataSource)
                .active(tenant).orElseThrow());

        var approvals = new JdbcTenantKnowledgeSchemaApprovalStore(dataSource);
        var service = new KnowledgeSchemaApprovalService(registry, approvals, policies,
                Clock.fixed(NOW, ZoneOffset.UTC), defaults);
        var firstRequest = service.request(tenant, "tenant.graph", "1.0", "author",
                "first request", NOW.plusSeconds(3600));
        assertEquals(firstPolicy.version(), firstRequest.approvalPolicyVersion());
        assertEquals(firstPolicy.digest(), firstRequest.approvalPolicyDigest());

        var secondPolicy = policies.createNext(tenant, new KnowledgeSchemaApprovalPolicy(1, Duration.ofDays(2)),
                Set.of("eligible-reviewer"), "tenant-admin", "restrict approval actors", NOW, 1);
        assertEquals(2, policies.state(tenant).generation());
        assertThrows(RuntimeException.class, () -> policies.createNext(tenant,
                new KnowledgeSchemaApprovalPolicy(1, Duration.ofDays(2)), Set.of(), "stale-admin",
                "stale policy edit", NOW, 1));
        assertEquals(2, policies.history(tenant, 10).size());
        assertEquals(2, secondPolicy.version());
        var restarted = new JdbcTenantKnowledgeSchemaApprovalPolicyStore(dataSource);
        assertEquals(secondPolicy, restarted.active(tenant).orElseThrow());
        assertEquals(2, restarted.state(tenant).generation());
        assertEquals(2, restarted.history(tenant, 10).size());

        var secondRequest = service.request(tenant, "tenant.graph", "1.0", "author",
                "second request", NOW.plusSeconds(3600));
        assertEquals(secondPolicy.version(), secondRequest.approvalPolicyVersion());
        assertEquals(Set.of("eligible-reviewer"), secondRequest.eligibleApprovers());
        var persisted = new JdbcTenantKnowledgeSchemaApprovalStore(dataSource)
                .find(tenant, secondRequest.requestId()).orElseThrow();
        assertEquals(secondRequest, persisted);
        assertThrows(RuntimeException.class, () -> service.decide(tenant, secondRequest.requestId(),
                "unlisted-reviewer", KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "not eligible"));
        var approved = service.decide(tenant, secondRequest.requestId(), "eligible-reviewer",
                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "approved");
        assertEquals(KnowledgeSchemaApprovalRequest.Status.APPROVED, approved.status());

        // Policy changes do not rewrite already persisted request snapshots.
        var oldRequest = new JdbcTenantKnowledgeSchemaApprovalStore(dataSource)
                .find(tenant, firstRequest.requestId()).orElseThrow();
        assertEquals(firstPolicy.version(), oldRequest.approvalPolicyVersion());
        assertEquals(2, oldRequest.requiredApprovals());
        assertTrue(new JdbcTenantKnowledgeSchemaApprovalPolicyStore(dataSource).active("other-tenant").isEmpty());
    }

    private static JdbcWaitRegistryIT.DriverManagerDataSource dataSource() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        return url == null || url.isBlank() ? null : new JdbcWaitRegistryIT.DriverManagerDataSource(url);
    }
}
