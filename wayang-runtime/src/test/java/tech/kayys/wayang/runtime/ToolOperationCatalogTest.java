package tech.kayys.wayang.runtime;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

class ToolOperationCatalogTest {

    private static final Profile PROFILE = Profile.fromEnvironment();
    private static final Map<String, Object> INPUT = Map.of("type", "object", "properties", Map.of("id", Map.of("type", "string")));
    private static final Map<String, Object> OUTPUT = Map.of("type", "object", "properties", Map.of("name", Map.of("type", "string")));

    private static ToolOperationDescriptor operation(String connector, String id, String version) {
        return new ToolOperationDescriptor(connector, id, version, id, "operation description", INPUT, OUTPUT,
                ToolOperationDescriptor.Access.READ, Set.of("records:read"), true,
                ToolOperationDescriptor.SideEffect.NONE, null);
    }

    private static WayangExtension extension(String id, ToolOperationDescriptor... operations) {
        return new WayangExtension() {
            @Override public String id() { return id; }
            @Override public List<ToolOperationDescriptor> toolOperations() { return List.of(operations); }
        };
    }

    @Test
    void descriptorsAreImmutableAndPreserveExactOperationVersion() {
        var properties = new java.util.LinkedHashMap<String, Object>();
        properties.put("id", Map.of("type", "string"));
        var schema = new java.util.LinkedHashMap<String, Object>();
        schema.put("type", "object");
        schema.put("properties", properties);
        var descriptor = new ToolOperationDescriptor("crm", "customer.get", "2.1.0", null, null, schema, OUTPUT,
                ToolOperationDescriptor.Access.READ, Set.of("customer:read"), true,
                ToolOperationDescriptor.SideEffect.NONE, null);
        properties.clear();
        assertEquals("object", descriptor.inputSchema().get("type"));
        assertThrows(UnsupportedOperationException.class, () -> descriptor.inputSchema().put("title", "mutable"));
        assertEquals("2.1.0", descriptor.version());
    }

    @Test
    void catalogCollectsOnlyRegisteredConnectorOperationsAndSortsDeterministically() {
        var extensions = Extensions.of(List.of(extension("crm-pack",
                operation("crm", "customer.update", "2.0.0"),
                operation("crm", "customer.get", "2.1.0"))), PROFILE);
        var catalog = ToolOperationCatalog.build(Set.of("crm"), List.of(), extensions);
        assertEquals(List.of("customer.get", "customer.update"),
                catalog.stream().map(ToolOperationDescriptor::operationId).toList());
        assertEquals("crm-pack", catalog.getFirst().source());
    }

    @Test
    void unregisteredConnectorOperationFailsClosed() {
        var extensions = Extensions.of(List.of(extension("crm-pack", operation("crm", "customer.get", "2.1.0"))), PROFILE);
        var error = assertThrows(IllegalStateException.class,
                () -> ToolOperationCatalog.build(Set.of("http"), List.of(), extensions));
        assertTrue(error.getMessage().contains("unregistered connector"));
    }

    @Test
    void duplicateOperationVersionFailsClosed() {
        var extensions = Extensions.of(List.of(
                extension("crm-a", operation("crm", "customer.get", "2.1.0")),
                extension("crm-b", operation("crm", "customer.get", "2.1.0"))), PROFILE);
        var error = assertThrows(IllegalStateException.class,
                () -> ToolOperationCatalog.build(Set.of("crm"), List.of(), extensions));
        assertTrue(error.getMessage().contains("described by both"));
    }

    @Test
    void validatesAccessAndSideEffectConsistency() {
        assertThrows(IllegalArgumentException.class, () -> new ToolOperationDescriptor("crm", "customer.delete", "1",
                null, null, INPUT, OUTPUT, ToolOperationDescriptor.Access.DELETE, Set.of(), true,
                ToolOperationDescriptor.SideEffect.EXTERNAL, null));
        assertThrows(IllegalArgumentException.class, () -> new ToolOperationDescriptor("crm", "customer.update", "1",
                null, null, INPUT, OUTPUT, ToolOperationDescriptor.Access.WRITE, Set.of(), true,
                ToolOperationDescriptor.SideEffect.NONE, null));
        assertThrows(IllegalArgumentException.class, () -> new ToolOperationDescriptor("crm", "Customer.Get", "1",
                null, null, INPUT, OUTPUT, ToolOperationDescriptor.Access.READ, Set.of(), true,
                ToolOperationDescriptor.SideEffect.NONE, null));
    }
}
