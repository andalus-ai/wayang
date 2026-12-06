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
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.Role;
import tech.kayys.wayang.rag.InMemoryTenantKnowledgeSchemaGovernanceStore;
import tech.kayys.wayang.rag.KnowledgeSchema;
import tech.kayys.wayang.rag.KnowledgeSchemaGovernanceService;
import tech.kayys.wayang.rag.RelationshipTypeDefinition;
import tech.kayys.wayang.rag.TenantKnowledgeSchemaRegistry;

class KnowledgeSchemaGovernanceResourceTest {

    @Test
    void rejectsNonAdminPrincipalsBeforeAccessingGovernanceStorage() {
        var resource = resource(new Principal("tenant-a", "viewer", Set.of(Role.VIEWER)),
                service(registry()));

        var error = assertThrows(ApiException.class, () -> resource.versions("example.graph"));

        assertEquals(ApiException.Code.FORBIDDEN, error.code());
    }

    @Test
    void derivesTenantAndActorFromAuthenticatedPrincipal() {
        var registry = registry();
        var service = service(registry);
        var resource = resource(new Principal("trusted-tenant", "authenticated-admin", Set.of(Role.ADMIN)), service);

        resource.register("example.graph",
                new KnowledgeSchemaGovernanceResource.RegisterSchemaRequest(
                        "1.0", Set.of("Organization"), Map.of()));

        var publication = resource.publish("example.graph", "1.0",
                new KnowledgeSchemaGovernanceResource.PublishRequest(null, "initial approval"));

        assertEquals("trusted-tenant", publication.tenantId());
        assertEquals("authenticated-admin", publication.publishedBy());
        assertTrue(service.schema("caller-supplied-tenant", "example.graph", "1.0").isEmpty());
    }

    private static KnowledgeSchemaGovernanceResource resource(Principal principal,
            KnowledgeSchemaGovernanceService service) {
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
        };
        return resource;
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
