package tech.kayys.wayang.knowledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.rag.EntityExtractor;
import tech.kayys.wayang.rag.GraphEntityLookup;
import tech.kayys.wayang.rag.InMemoryGraphStore;
import tech.kayys.wayang.rag.KnowledgeSchema;
import tech.kayys.wayang.rag.RelationshipExtractor;
import tech.kayys.wayang.rag.TenantKnowledgeSchemaRegistry;
import tech.kayys.wayang.rag.RelationshipTypeDefinition;
import tech.kayys.wayang.runtime.ServiceHandler;

class TenantRegistryGraphIngestConnectorTest {

    @Test
    void resolvesSchemaOnlyWithinRuntimeTenantAndIgnoresWorkflowTenantInput() throws Exception {
        KnowledgeSchema schema = schema();
        Map<String, KnowledgeSchema> schemas = Map.of("tenant-a", schema);
        AtomicInteger extractionCalls = new AtomicInteger();
        TenantKnowledgeSchemaRegistry registry = new TenantKnowledgeSchemaRegistry() {
            @Override
            public void register(String tenantId, KnowledgeSchema value) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Optional<KnowledgeSchema> find(String tenantId, String schemaId, String version) {
                return Optional.ofNullable(schemas.get(tenantId))
                        .filter(value -> value.schemaId().equals(schemaId) && value.version().equals(version));
            }

            @Override
            public List<KnowledgeSchema> versions(String tenantId, String schemaId) {
                return schemas.containsKey(tenantId) ? List.of(schemas.get(tenantId)) : List.of();
            }
        };
        GraphEntityLookup lookup = (tenant, collection, types, limit) -> List.of();
        EntityExtractor entities = input -> {
            extractionCalls.incrementAndGet();
            return List.of();
        };
        RelationshipExtractor relationships = (input, candidates) -> List.of();
        var connector = new TenantRegistryGraphIngestConnector(new InMemoryGraphStore(), null,
                lookup, entities, relationships, registry);

        Map<String, Object> config = Map.of(
                "wayang.tenant", "tenant-a",
                "graphSchemaId", schema.schemaId(),
                "graphSchemaVersion", schema.version(),
                "graphCollection", "default");
        Map<String, Object> inputs = Map.of(
                "sourceId", "doc-1",
                "sourceVersion", "v1",
                "text", "No entities are present.",
                "wayang.tenant", "tenant-b");

        Map<String, Object> result = connector.call(config, inputs);
        assertFalse(Boolean.TRUE.equals(result.get("error")));
        assertEquals(1, extractionCalls.get());
    }

    @Test
    void rejectsMissingOrForeignTenantBeforeExtraction() {
        KnowledgeSchema schema = schema();
        AtomicInteger extractionCalls = new AtomicInteger();
        TenantKnowledgeSchemaRegistry registry = new TenantKnowledgeSchemaRegistry() {
            @Override public void register(String tenantId, KnowledgeSchema value) { }
            @Override public Optional<KnowledgeSchema> find(String tenantId, String schemaId, String version) {
                return "tenant-a".equals(tenantId) ? Optional.of(schema) : Optional.empty();
            }
            @Override public List<KnowledgeSchema> versions(String tenantId, String schemaId) { return List.of(); }
        };
        EntityExtractor entities = input -> {
            extractionCalls.incrementAndGet();
            return List.of();
        };
        var connector = new TenantRegistryGraphIngestConnector(new InMemoryGraphStore(), null,
                (tenant, collection, types, limit) -> List.of(), entities,
                (input, candidates) -> List.of(), registry);
        Map<String, Object> inputs = Map.of("sourceId", "doc-1", "text", "Some text");

        assertThrows(ServiceHandler.ConnectorException.class,
                () -> connector.call(Map.of("graphSchemaId", schema.schemaId(),
                        "graphSchemaVersion", schema.version()), inputs));
        assertThrows(ServiceHandler.ConnectorException.class,
                () -> connector.call(Map.of("wayang.tenant", "tenant-b",
                        "graphSchemaId", schema.schemaId(), "graphSchemaVersion", schema.version()), inputs));
        assertEquals(0, extractionCalls.get());
    }

    private static KnowledgeSchema schema() {
        return new KnowledgeSchema("example.graph", "1.0",
                Set.of("Organization"),
                Map.of("RELATED_TO", new RelationshipTypeDefinition(
                        "RELATED_TO", Set.of("Organization"), Set.of("Organization"))));
    }
}
