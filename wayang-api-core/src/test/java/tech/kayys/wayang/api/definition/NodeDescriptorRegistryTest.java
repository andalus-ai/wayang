package tech.kayys.wayang.api.definition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.bpmn.ElementType;

class NodeDescriptorRegistryTest {

    @Test
    void adaptsEveryBpmnCatalogEntryWithoutReplacingItsDomainSemantics() {
        NodeDescriptorRegistry registry = NodeDescriptorRegistry.builtins();

        assertEquals(NodeCatalog.entries().size(), registry.descriptors().size());
        for (ElementType element : ElementType.values()) {
            NodeDescriptor descriptor = registry.require(
                    "wayang.bpmn/" + element.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'));
            assertEquals(element.name(), descriptor.legacyType());
            assertEquals("wayang-bpmn", descriptor.capabilityPack());
            assertEquals(element.defaultExecutorType(), descriptor.attributes().get("defaultExecutorType"));
            assertEquals(NodeCatalog.entry(element).configSchema(), descriptor.configSchema());
            assertEquals(element.isWait(), descriptor.attributes().get("waits"));
        }
        assertEquals(NodePortDescriptor.Cardinality.SINGLE,
                registry.require("wayang.bpmn/start-event").ports().getFirst().cardinality());
        assertEquals(NodePortDescriptor.Cardinality.MANY,
                registry.require("wayang.bpmn/exclusive-gateway").ports().getFirst().cardinality());
    }

    @Test
    void separatesConfigSchemaFromTypedPortsAndDefaultsMissingInputsToAdvisory() {
        NodeDescriptor node = new NodeDescriptor("acme.storage/read", "1.2.0", "Read file",
                "storage", "acme-storage", null, Map.of("type", "object"),
                List.of(new NodePortDescriptor("file", NodePortDescriptor.Direction.INPUT,
                        "acme.schema/asset-ref/v1", true, false,
                        NodePortDescriptor.MissingInputPolicy.ADVISORY,
                        NodePortDescriptor.Cardinality.SINGLE, 1, false)),
                Map.of());

        assertEquals("object", node.configSchema().get("type"));
        assertTrue(node.ports().getFirst().required());
        assertEquals(NodePortDescriptor.MissingInputPolicy.ADVISORY, node.ports().getFirst().missingInputPolicy());
    }

    @Test
    void optionalInputCannotBeBlockingAndOutputCannotBeRequired() {
        assertThrows(IllegalArgumentException.class, () -> new NodePortDescriptor("input",
                NodePortDescriptor.Direction.INPUT, "acme.schema/value/v1", false, true,
                NodePortDescriptor.MissingInputPolicy.BLOCKING, NodePortDescriptor.Cardinality.SINGLE, 1, false));
        assertThrows(IllegalArgumentException.class, () -> new NodePortDescriptor("output",
                NodePortDescriptor.Direction.OUTPUT, "acme.schema/value/v1", true, false,
                NodePortDescriptor.MissingInputPolicy.ADVISORY, NodePortDescriptor.Cardinality.SINGLE, 1, false));
    }

    @Test
    void duplicatePortIdsAndNodeTypeIdsAreRejected() {
        NodePortDescriptor port = new NodePortDescriptor("value", NodePortDescriptor.Direction.INPUT,
                "acme.schema/value/v1", false, true, NodePortDescriptor.MissingInputPolicy.ADVISORY,
                NodePortDescriptor.Cardinality.SINGLE, 1, false);
        assertThrows(IllegalArgumentException.class, () -> new NodeDescriptor("acme.test/node", "1.0.0",
                "Test", "test", "acme-test", null, Map.of("type", "object"), List.of(port, port), Map.of()));

        NodeDescriptor one = new NodeDescriptor("acme.test/node", "1.0.0", "One",
                "test", "acme-test", null, Map.of("type", "object"), List.of(), Map.of());
        NodeDescriptor two = new NodeDescriptor("acme.test/node", "2.0.0", "Two",
                "test", "acme-test", null, Map.of("type", "object"), List.of(), Map.of());
        assertThrows(IllegalStateException.class, () -> NodeDescriptorRegistry.withDescriptors(List.of(one, two)));
    }

    @Test
    void descriptorMetadataIsDeeplyImmutable() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("hint", "file");
        Map<String, Object> attributes = new LinkedHashMap<>();
        attributes.put("editor", nested);
        NodeDescriptor descriptor = new NodeDescriptor("acme.storage/read", "1.0.0", "Read",
                "storage", "acme-storage", null, Map.of("type", "object"), List.of(), attributes);
        nested.put("hint", "changed");

        @SuppressWarnings("unchecked")
        Map<String, Object> editor = (Map<String, Object>) descriptor.attributes().get("editor");
        assertEquals("file", editor.get("hint"));
        assertThrows(UnsupportedOperationException.class, () -> editor.put("hint", "changed"));
    }

    @Test
    void unknownNodeTypeFailsExplicitly() {
        assertFalse(NodeDescriptorRegistry.builtins().find("unknown.node/type").isPresent());
        assertThrows(IllegalArgumentException.class, () -> NodeDescriptorRegistry.builtins().require("unknown.node/type"));
    }
}
