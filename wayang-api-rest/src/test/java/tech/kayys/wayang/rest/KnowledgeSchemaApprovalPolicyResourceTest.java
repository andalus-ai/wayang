package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.rag.InMemoryTenantKnowledgeSchemaApprovalPolicyStore;

class KnowledgeSchemaApprovalPolicyResourceTest {
    @Test
    void tenantAdminCanCreateImmutablePolicyRevisionsAndReaderCannotChangeThem() {
        var store = new InMemoryTenantKnowledgeSchemaApprovalPolicyStore();
        var reader = resource(new Principal("tenant-a", "reader", Set.of(),
                Set.of(Permission.KNOWLEDGE_SCHEMA_READ)), store);
        assertThrows(ApiException.class, () -> reader.create(
                new KnowledgeSchemaApprovalPolicyResource.PolicyRevisionBody(1, 3600, Set.of(), "unauthorized")));

        var admin = resource(new Principal("tenant-a", "tenant-admin", Set.of(),
                Set.of(Permission.KNOWLEDGE_SCHEMA_READ, Permission.KNOWLEDGE_SCHEMA_POLICY_MANAGE)), store);
        var first = admin.create(new KnowledgeSchemaApprovalPolicyResource.PolicyRevisionBody(
                2, 86_400, Set.of("reviewer-a", "reviewer-b"), "initial governed policy"));
        assertEquals(1, first.version());
        assertEquals("tenant-admin", first.createdBy());
        assertEquals(Set.of("reviewer-a", "reviewer-b"), first.eligibleApprovers());

        var second = admin.create(new KnowledgeSchemaApprovalPolicyResource.PolicyRevisionBody(
                1, 3600, Set.of(), "temporary controlled single-review policy"));
        assertEquals(2, second.version());
        assertEquals(1, admin.active().version());
        assertEquals(2, admin.history(20).size());
        assertEquals(1, store.active("tenant-a").orElseThrow().version());
        assertTrue(store.active("tenant-b").isEmpty());
    }

    private static KnowledgeSchemaApprovalPolicyResource resource(Principal principal,
            InMemoryTenantKnowledgeSchemaApprovalPolicyStore store) {
        var resource = new KnowledgeSchemaApprovalPolicyResource();
        resource.principals = new Principals() {
            @Override public Principal current() { return principal; }
        };
        resource.governance = new KnowledgeSchemaGovernanceConfig() {
            @Override public tech.kayys.wayang.rag.TenantKnowledgeSchemaApprovalPolicyStore approvalPolicyStore() {
                return store;
            }
        };
        resource.clock = Clock.fixed(Instant.parse("2026-12-08T00:00:00Z"), ZoneOffset.UTC);
        return resource;
    }
}
