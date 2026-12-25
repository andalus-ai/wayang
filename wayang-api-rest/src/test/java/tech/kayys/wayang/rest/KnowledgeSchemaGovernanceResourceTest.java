package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.Role;
import tech.kayys.wayang.rag.InMemoryTenantKnowledgeSchemaGovernanceStore;
import tech.kayys.wayang.rag.InMemoryTenantKnowledgeSchemaApprovalStore;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalDecision;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalPolicy;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalService;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalRequest;
import tech.kayys.wayang.rag.KnowledgeSchema;
import tech.kayys.wayang.rag.KnowledgeSchemaGovernanceService;
import tech.kayys.wayang.rag.TenantKnowledgeSchemaRegistry;

class KnowledgeSchemaGovernanceResourceTest {

    @Test
    void viewerCanReadSchemaMetadataButCannotRegister() {
        var service = service(registry());
        var resource = resource(new Principal("tenant-a", "viewer", Set.of(Role.VIEWER)), service);

        assertDoesNotThrow(() -> resource.versions("example.graph"));
        var error = assertThrows(ApiException.class, () -> resource.register("example.graph",
                new KnowledgeSchemaGovernanceResource.RegisterSchemaRequest("1.0", Set.of("Organization"), Map.of())));
        assertEquals(ApiException.Code.FORBIDDEN, error.code());
        assertTrue(error.getMessage().contains(Permission.KNOWLEDGE_SCHEMA_REGISTER.name()));
    }

    @Test
    void registrationDoesNotImplyPublicationOrActivation() {
        var service = service(registry());
        var registrar = resource(granted(Permission.KNOWLEDGE_SCHEMA_REGISTER), service);

        registrar.register("example.graph",
                new KnowledgeSchemaGovernanceResource.RegisterSchemaRequest("1.0", Set.of("Organization"), Map.of()));

        assertThrows(ApiException.class, () -> registrar.publish("example.graph", "1.0",
                new KnowledgeSchemaGovernanceResource.PublishRequest(null, "approval")));
        assertThrows(ApiException.class, () -> registrar.activate("example.graph", "1.0",
                new KnowledgeSchemaGovernanceResource.TransitionRequest(0, "activate")));
        var publisher = resource(granted(Permission.KNOWLEDGE_SCHEMA_PUBLISH), service);
        var missingApproval = assertThrows(ApiException.class, () -> publisher.publish("example.graph", "1.0",
                new KnowledgeSchemaGovernanceResource.PublishRequest(null, "missing approval")));
        assertEquals(ApiException.Code.BAD_REQUEST, missingApproval.code());
    }

    @Test
    void approvalRequestAndDecisionEndpointsRequireIndependentCapabilities() {
        var registry = registry();
        var service = service(registry);
        var approvals = approvalService(registry);
        service.register("tenant-a", schema("1.0"));
        var requester = resource(new Principal("tenant-a", "requester", Set.of(),
                Set.of(Permission.KNOWLEDGE_SCHEMA_REQUEST_APPROVAL)), service, approvals);
        var request = requester.requestApproval("example.graph", "1.0",
                new KnowledgeSchemaGovernanceResource.ApprovalRequestBody(
                        "release candidate", Instant.parse("2026-12-08T00:00:00Z")));

        var reviewer = resource(new Principal("tenant-a", "reviewer-a", Set.of(),
                Set.of(Permission.KNOWLEDGE_SCHEMA_APPROVE)), service, approvals);
        var decided = reviewer.decideApproval("example.graph", request.requestId(),
                new KnowledgeSchemaGovernanceResource.ApprovalDecisionBody(
                        KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "reviewed"));
        assertEquals("reviewer-a", decided.decisions().get(0).actor());

        var publisherWithoutApprovalGrant = resource(granted(Permission.KNOWLEDGE_SCHEMA_PUBLISH), service, approvals);
        assertEquals(ApiException.Code.FORBIDDEN,
                assertThrows(ApiException.class, () -> publisherWithoutApprovalGrant.requestApproval(
                        "example.graph", "1.0", new KnowledgeSchemaGovernanceResource.ApprovalRequestBody(
                                "not allowed", Instant.parse("2026-12-08T00:00:00Z")))).code());
        var reader = resource(new Principal("tenant-a", "reader", Set.of(Role.VIEWER)), service, approvals);
        assertEquals(ApiException.Code.FORBIDDEN,
                assertThrows(ApiException.class, () -> reader.decideApproval("example.graph", request.requestId(),
                        new KnowledgeSchemaGovernanceResource.ApprovalDecisionBody(
                                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "not allowed"))).code());
    }

    @Test
    void publicationDoesNotImplyActivation() {
        var registry = registry();
        var service = service(registry);
        service.register("tenant-a", schema("1.0"));
        var approvalService = approvalService(registry);
        var approval = approve("tenant-a", "example.graph", "1.0", service, approvalService);
        var publisher = resource(new Principal("tenant-a", "publisher", Set.of(),
                Set.of(Permission.KNOWLEDGE_SCHEMA_PUBLISH)), service, approvalService);

        publisher.publish("example.graph", "1.0",
                new KnowledgeSchemaGovernanceResource.PublishRequest(null, "initial publication", approval.requestId()));

        assertThrows(ApiException.class, () -> publisher.activate("example.graph", "1.0",
                new KnowledgeSchemaGovernanceResource.TransitionRequest(0, "activate")));
    }

    @Test
    void activationRequiresItsOwnPermissionAndUsesExpectedGeneration() {
        var service = service(registry());
        service.register("tenant-a", schema("1.0"));
        service.publish("tenant-a", "example.graph", "1.0", null, "publisher", "initial approval");
        var activator = resource(granted(Permission.KNOWLEDGE_SCHEMA_ACTIVATE), service);

        var state = activator.activate("example.graph", "1.0",
                new KnowledgeSchemaGovernanceResource.TransitionRequest(0, "activate"));

        assertEquals("1.0", state.activeVersion());
        assertEquals(1, state.generation());
    }

    @Test
    void publisherCannotActivateTheirOwnSchemaVersion() {
        var registry = registry();
        var service = service(registry);
        service.register("tenant-a", schema("1.0"));
        var approvalService = approvalService(registry);
        var approval = approve("tenant-a", "example.graph", "1.0", service, approvalService);
        var publisherAndActivator = resource(new Principal("tenant-a", "same-operator", Set.of(),
                Set.of(Permission.KNOWLEDGE_SCHEMA_PUBLISH, Permission.KNOWLEDGE_SCHEMA_ACTIVATE)), service, approvalService);
        publisherAndActivator.publish("example.graph", "1.0",
                new KnowledgeSchemaGovernanceResource.PublishRequest(null, "publish", approval.requestId()));

        var error = assertThrows(ApiException.class, () -> publisherAndActivator.activate("example.graph", "1.0",
                new KnowledgeSchemaGovernanceResource.TransitionRequest(0, "activate own version")));
        assertEquals(ApiException.Code.CONFLICT, error.code());
        assertTrue(error.getMessage().contains("separation of duties"));
    }

    @Test
    void derivesTenantAndActorFromAuthenticatedPrincipal() {
        var registry = registry();
        var service = service(registry);
        var approvalService = approvalService(registry);
        var resource = resource(new Principal("trusted-tenant", "authenticated-publisher", Set.of(),
                Set.of(Permission.KNOWLEDGE_SCHEMA_REGISTER, Permission.KNOWLEDGE_SCHEMA_PUBLISH)), service, approvalService);

        resource.register("example.graph",
                new KnowledgeSchemaGovernanceResource.RegisterSchemaRequest(
                        "1.0", Set.of("Organization"), Map.of()));

        var approval = approve("trusted-tenant", "example.graph", "1.0", service, approvalService);
        var publication = resource.publish("example.graph", "1.0",
                new KnowledgeSchemaGovernanceResource.PublishRequest(null, "initial approval", approval.requestId()));

        assertEquals("trusted-tenant", publication.tenantId());
        assertEquals("authenticated-publisher", publication.publishedBy());
        assertTrue(service.schema("caller-supplied-tenant", "example.graph", "1.0").isEmpty());
    }

    @Test
    void designerCanInspectButCannotGovernSchemasByDefault() {
        assertTrue(Role.DESIGNER.permissions().contains(Permission.KNOWLEDGE_SCHEMA_READ));
        assertFalse(Role.DESIGNER.permissions().contains(Permission.KNOWLEDGE_SCHEMA_REGISTER));
        assertFalse(Role.DESIGNER.permissions().contains(Permission.KNOWLEDGE_SCHEMA_PUBLISH));
        assertFalse(Role.DESIGNER.permissions().contains(Permission.KNOWLEDGE_SCHEMA_REQUEST_APPROVAL));
        assertFalse(Role.DESIGNER.permissions().contains(Permission.KNOWLEDGE_SCHEMA_APPROVE));
        assertFalse(Role.DESIGNER.permissions().contains(Permission.KNOWLEDGE_SCHEMA_REVOKE_APPROVAL));
        assertFalse(Role.DESIGNER.permissions().contains(Permission.KNOWLEDGE_SCHEMA_POLICY_MANAGE));
        assertFalse(Role.DESIGNER.permissions().contains(Permission.KNOWLEDGE_SCHEMA_ACTIVATE));
    }

    @Test
    void approvalRevocationRequiresDedicatedPermissionAndRecordsAuthenticatedActor() {
        var registry = registry();
        var service = service(registry);
        service.register("tenant-a", schema("1.0"));
        var approvals = approvalService(registry);
        var request = approvals.request("tenant-a", "example.graph", "1.0", "requester",
                "withdrawable candidate", Instant.parse("2026-12-08T00:00:00Z"));
        var unauthorized = resource(granted(Permission.KNOWLEDGE_SCHEMA_READ), service, approvals);
        assertEquals(ApiException.Code.FORBIDDEN,
                assertThrows(ApiException.class, () -> unauthorized.revokeApproval("example.graph",
                        request.requestId(), new KnowledgeSchemaGovernanceResource.RevokeApprovalBody("withdraw"))).code());

        var governor = resource(new Principal("tenant-a", "governor", Set.of(),
                Set.of(Permission.KNOWLEDGE_SCHEMA_REVOKE_APPROVAL)), service, approvals);
        var revoked = governor.revokeApproval("example.graph", request.requestId(),
                new KnowledgeSchemaGovernanceResource.RevokeApprovalBody("risk review failed"));
        assertEquals("governor", approvals.history("tenant-a", request.requestId(), 20).get(1).actor());
        assertEquals(KnowledgeSchemaApprovalRequest.Status.REVOKED, revoked.status());
        assertEquals("risk review failed", approvals.history("tenant-a", request.requestId(), 20).get(1).reason());
    }

    private static Principal granted(Permission permission) {
        return new Principal("tenant-a", "schema-user", Set.of(), Set.of(permission));
    }

    private static KnowledgeSchema schema(String version) {
        return new KnowledgeSchema("example.graph", version, Set.of("Organization"), Map.of());
    }

    private static KnowledgeSchemaGovernanceResource resource(Principal principal,
            KnowledgeSchemaGovernanceService service) {
        return resource(principal, service, approvalService(registry()));
    }

    private static KnowledgeSchemaGovernanceResource resource(Principal principal,
            KnowledgeSchemaGovernanceService service, KnowledgeSchemaApprovalService approvalService) {
        var resource = new KnowledgeSchemaGovernanceResource();
        resource.principals = new Principals() {
            @Override
            public Principal current() {
                return principal;
            }
        };
        resource.governance = new KnowledgeSchemaGovernanceConfig() {
            @Override
            public KnowledgeSchemaGovernanceService service() {
                return service;
            }
            @Override
            public KnowledgeSchemaApprovalService approvalService() {
                return approvalService;
            }
        };
        return resource;
    }

    private static KnowledgeSchemaApprovalService approvalService(TenantKnowledgeSchemaRegistry registry) {
        return new KnowledgeSchemaApprovalService(registry, new InMemoryTenantKnowledgeSchemaApprovalStore(),
                Clock.fixed(Instant.parse("2026-12-06T00:00:00Z"), ZoneOffset.UTC),
                KnowledgeSchemaApprovalPolicy.secureDefaults());
    }

    private static tech.kayys.wayang.rag.KnowledgeSchemaApprovalRequest approve(String tenant, String schemaId,
            String version, KnowledgeSchemaGovernanceService service, KnowledgeSchemaApprovalService approvals) {
        var request = approvals.request(tenant, schemaId, version, "requester", "publish candidate",
                Instant.parse("2026-12-08T00:00:00Z"));
        approvals.decide(tenant, request.requestId(), "reviewer-a",
                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "reviewed");
        return approvals.decide(tenant, request.requestId(), "reviewer-b",
                KnowledgeSchemaApprovalDecision.Outcome.APPROVE, "reviewed");
    }

    private static KnowledgeSchemaGovernanceService service(TenantKnowledgeSchemaRegistry registry) {
        return new KnowledgeSchemaGovernanceService(registry, new InMemoryTenantKnowledgeSchemaGovernanceStore(),
                Clock.fixed(Instant.parse("2026-12-06T00:00:00Z"), ZoneOffset.UTC));
    }

    private static TenantKnowledgeSchemaRegistry registry() {
        return new TenantKnowledgeSchemaRegistry() {
            private final Map<String, KnowledgeSchema> schemas = new java.util.HashMap<>();

            @Override
            public void register(String tenantId, KnowledgeSchema schema) {
                String key = tenantId + "|" + schema.schemaId() + "|" + schema.version();
                KnowledgeSchema existing = schemas.putIfAbsent(key, schema);
                if (existing != null && !existing.equals(schema)) {
                    throw new tech.kayys.wayang.rag.RagException("schema version is immutable");
                }
            }

            @Override
            public Optional<KnowledgeSchema> find(String tenantId, String schemaId, String version) {
                return Optional.ofNullable(schemas.get(tenantId + "|" + schemaId + "|" + version));
            }

            @Override
            public java.util.List<KnowledgeSchema> versions(String tenantId, String schemaId) {
                return schemas.entrySet().stream()
                        .filter(entry -> entry.getKey().startsWith(tenantId + "|" + schemaId + "|"))
                        .map(Map.Entry::getValue)
                        .toList();
            }
        };
    }
}
