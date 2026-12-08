package tech.kayys.wayang.rag;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

class KnowledgeSchemaApprovalServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-06T10:00:00Z");

    @Test
    void approvalRequiresQuorumFromIndependentActorsAndBindsExactSchemaDigest() {
        var registry = registry();
        var schema = schema("1.0");
        registry.register("tenant-a", schema);
        var service = service(registry, new InMemoryTenantKnowledgeSchemaApprovalStore(),
                new KnowledgeSchemaApprovalPolicy(2));
        var request = service.request("tenant-a", "example.graph", "1.0", "author", "review schema",
                NOW.plusSeconds(3600));

        assertEquals(KnowledgeSchemaFingerprint.sha256(schema), request.schemaDigest());
        assertEquals(KnowledgeSchemaApprovalRequest.Status.PENDING, request.status());
        var first = service.decide("tenant-a", request.requestId(), "reviewer-a",
                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "looks good");
        assertEquals(1, first.approvalCount());
        assertEquals(KnowledgeSchemaApprovalRequest.Status.PENDING, first.status());
        var approved = service.decide("tenant-a", request.requestId(), "reviewer-b",
                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "approved");
        assertEquals(KnowledgeSchemaApprovalRequest.Status.APPROVED, approved.status());
        assertEquals(2, approved.approvalCount());
        var replay = service.decide("tenant-a", request.requestId(), "reviewer-b",
                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "approved");
        assertEquals(KnowledgeSchemaApprovalRequest.Status.APPROVED, replay.status());
        assertEquals(2, replay.decisions().size());
    }

    @Test
    void requesterCannotDecideAndEachApproverHasOneImmutableDecision() {
        var registry = registry();
        registry.register("tenant-a", schema("1.0"));
        var service = service(registry, new InMemoryTenantKnowledgeSchemaApprovalStore(),
                new KnowledgeSchemaApprovalPolicy(2));
        var request = service.request("tenant-a", "example.graph", "1.0", "author", "review",
                NOW.plusSeconds(3600));

        assertThrows(RagException.class, () -> service.decide("tenant-a", request.requestId(), "author",
                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "self approve"));
        service.decide("tenant-a", request.requestId(), "reviewer",
                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "approve");
        assertThrows(RagException.class, () -> service.decide("tenant-a", request.requestId(), "reviewer",
                KnowledgeSchemaApprovalDecision.Outcome.REJECT, "change my mind"));
    }

    @Test
    void rejectionAndExpiryAreTerminalAndTenantScoped() {
        var registry = registry();
        registry.register("tenant-a", schema("1.0"));
        var store = new InMemoryTenantKnowledgeSchemaApprovalStore();
        var service = service(registry, store, KnowledgeSchemaApprovalPolicy.singleApprover());
        var rejected = service.request("tenant-a", "example.graph", "1.0", "author", "review",
                NOW.plusSeconds(3600));
        var result = service.decide("tenant-a", rejected.requestId(), "reviewer",
                KnowledgeSchemaApprovalDecision.Outcome.REJECT, "breaking change");
        assertEquals(KnowledgeSchemaApprovalRequest.Status.REJECTED, result.status());
        assertThrows(RagException.class, () -> service.decide("tenant-a", rejected.requestId(), "reviewer-2",
                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "too late"));

        var expiring = service.request("tenant-a", "example.graph", "1.0", "author", "second review",
                NOW.plusSeconds(10));
        var expired = store.expire("tenant-a", expiring.requestId(), NOW.plusSeconds(10));
        assertEquals(KnowledgeSchemaApprovalRequest.Status.EXPIRED, expired.status());
        assertEquals(KnowledgeSchemaApprovalEvent.Type.EXPIRED,
                store.history("tenant-a", expiring.requestId(), 20).get(1).type());
        assertTrue(service.find("tenant-b", expiring.requestId()).isEmpty());
        assertThrows(RagException.class, () -> service.request("tenant-b", "example.graph", "1.0", "author",
                "foreign tenant", NOW.plusSeconds(3600)));
    }

    @Test
    void revocationIsExplicitAndApprovalExpiryMustBeFuture() {
        var registry = registry();
        registry.register("tenant-a", schema("1.0"));
        var service = service(registry, new InMemoryTenantKnowledgeSchemaApprovalStore(),
                KnowledgeSchemaApprovalPolicy.singleApprover());
        assertThrows(RagException.class, () -> service.request("tenant-a", "example.graph", "1.0", "author",
                "expired at creation", NOW));
        var request = service.request("tenant-a", "example.graph", "1.0", "author", "review",
                NOW.plusSeconds(3600));
        service.decide("tenant-a", request.requestId(), "reviewer",
                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "approved");
        var revoked = service.revoke("tenant-a", request.requestId(), "governor", "withdraw approval");
        assertEquals(KnowledgeSchemaApprovalRequest.Status.REVOKED, revoked.status());
        var history = service.history("tenant-a", request.requestId(), 20);
        assertEquals(3, history.size());
        assertEquals(KnowledgeSchemaApprovalEvent.Type.REVOKED, history.get(2).type());
        assertEquals("governor", history.get(2).actor());
        assertEquals("withdraw approval", history.get(2).reason());
    }

    @Test
    void approvalPolicyBoundsQuorumAndRequestLifetime() {
        assertThrows(RagException.class, () -> new KnowledgeSchemaApprovalPolicy(0));
        assertThrows(RagException.class, () -> new KnowledgeSchemaApprovalPolicy(21));
        assertThrows(RagException.class, () -> new KnowledgeSchemaApprovalPolicy(2, java.time.Duration.ofDays(366)));

        var registry = registry();
        registry.register("tenant-a", schema("1.0"));
        var service = service(registry, new InMemoryTenantKnowledgeSchemaApprovalStore(),
                new KnowledgeSchemaApprovalPolicy(3, java.time.Duration.ofDays(2)));
        var request = service.request("tenant-a", "example.graph", "1.0", "author", "bounded review",
                NOW.plusSeconds(2 * 24 * 60 * 60));
        assertEquals(3, request.requiredApprovals());
        assertThrows(RagException.class, () -> service.request("tenant-a", "example.graph", "1.0", "author",
                "excessive expiry", NOW.plusSeconds(2 * 24 * 60 * 60 + 1)));
    }

    @Test
    void tenantPolicyRevisionsAreImmutableAndApprovalRequestsPinTheirExactPolicy() {
        var registry = registry();
        registry.register("tenant-a", schema("1.0"));
        var policies = new InMemoryTenantKnowledgeSchemaApprovalPolicyStore();
        var approvals = new InMemoryTenantKnowledgeSchemaApprovalStore();
        var service = new KnowledgeSchemaApprovalService(registry, approvals, policies,
                Clock.fixed(NOW, ZoneOffset.UTC), KnowledgeSchemaApprovalPolicy.secureDefaults());

        var first = service.request("tenant-a", "example.graph", "1.0", "author",
                "request under initial tenant policy", NOW.plusSeconds(3600));
        assertEquals(1, first.approvalPolicyVersion());
        assertEquals(2, first.requiredApprovals());

        var revision = policies.createNext("tenant-a",
                new KnowledgeSchemaApprovalPolicy(1, java.time.Duration.ofDays(7)),
                Set.of("reviewer-approved"), "tenant-admin", "restrict eligible reviewers", NOW.plusSeconds(1));
        assertEquals(2, revision.version());
        assertNotEquals(first.approvalPolicyDigest(), revision.digest());

        var second = service.request("tenant-a", "example.graph", "1.0", "author",
                "request under restricted policy", NOW.plusSeconds(3600));
        assertEquals(2, second.approvalPolicyVersion());
        assertEquals(Set.of("reviewer-approved"), second.eligibleApprovers());
        assertEquals(1, second.requiredApprovals());
        assertThrows(RagException.class, () -> service.decide("tenant-a", second.requestId(), "unlisted-reviewer",
                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "not eligible"));
        assertEquals(KnowledgeSchemaApprovalRequest.Status.APPROVED,
                service.decide("tenant-a", second.requestId(), "reviewer-approved",
                        KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "eligible review").status());

        assertEquals(1, service.find("tenant-a", first.requestId()).orElseThrow().approvalPolicyVersion());
        assertEquals(2, service.find("tenant-a", first.requestId()).orElseThrow().requiredApprovals());
        assertTrue(policies.active("tenant-b").isEmpty());
        assertEquals(2, policies.history("tenant-a", 10).size());
    }

    private static KnowledgeSchemaApprovalService service(TenantKnowledgeSchemaRegistry registry,
            TenantKnowledgeSchemaApprovalStore store, KnowledgeSchemaApprovalPolicy policy) {
        return new KnowledgeSchemaApprovalService(registry, store, Clock.fixed(NOW, ZoneOffset.UTC), policy);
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
                return schemas.entrySet().stream().filter(e -> e.getKey().startsWith(tenantId + "|"))
                        .map(Map.Entry::getValue).filter(s -> s.schemaId().equals(schemaId)).toList();
            }
        };
    }

    private static KnowledgeSchema schema(String version) {
        return new KnowledgeSchema("example.graph", version, Set.of("Organization"),
                Map.of("RELATED_TO", new RelationshipTypeDefinition("RELATED_TO",
                        Set.of("Organization"), Set.of("Organization"))));
    }
}
