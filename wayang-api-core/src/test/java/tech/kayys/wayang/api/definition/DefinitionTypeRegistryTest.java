package tech.kayys.wayang.api.definition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class DefinitionTypeRegistryTest {

    @Test
    void builtinsResolveLegacyKindsWithoutChangingPersistenceEnum() {
        DefinitionTypeRegistry registry = DefinitionTypeRegistry.builtins();

        assertEquals("wayang.process/v1", registry.find(DefinitionKind.PROCESS).orElseThrow().apiVersion());
        assertEquals("wayang.agent/v1", registry.find(DefinitionKind.AGENT).orElseThrow().apiVersion());
        assertEquals(5, registry.descriptors().size());
        assertEquals(List.of("wayang.bpmn"), registry.require("wayang.process/v1").studioEngineIds());
        assertEquals(List.of("wayang.dmn"), registry.require("wayang.decision/v1").studioEngineIds());
        assertEquals(List.of("andalus.agent"), registry.require("wayang.agent/v1").studioEngineIds());
        assertEquals(List.of("wayang.integration"),
                registry.require("wayang.integration.pipeline/v1").studioEngineIds());
        assertTrue(registry.require("wayang.skill/v1").studioEngineIds().isEmpty());
        assertTrue(registry.descriptors().stream().allMatch(type -> type.engineIds().isEmpty()),
                "Studio ownership must not be interpreted as an installed runtime adapter");
    }

    @Test
    void extensionTypesDoNotNeedLegacyEnumValues() {
        DefinitionTypeDescriptor custom = new DefinitionTypeDescriptor(
                "acme.invoice/v1", "Invoice", null,
                Map.of("type", "object", "required", List.of("invoiceNumber"),
                        "properties", Map.of("invoiceNumber", Map.of("type", "string"))));
        DefinitionTypeRegistry registry = DefinitionTypeRegistry.withDescriptors(List.of(custom));

        assertEquals(custom, registry.require("acme.invoice/v1"));
        assertTrue(registry.validate("acme.invoice/v1", Map.of("invoiceNumber", "INV-1")).isEmpty());
        assertFalse(registry.validate("acme.invoice/v1", Map.of()).isEmpty());
    }

    @Test
    void runtimeAdapterAndStudioEngineDeclarationsRemainIndependent() {
        DefinitionTypeDescriptor descriptor = new DefinitionTypeDescriptor(
                "acme.invoice/v1", "Invoice", null, Map.of(),
                List.of("acme.runtime.adapter"), List.of("acme.studio.engine"));

        assertEquals(List.of("acme.runtime.adapter"), descriptor.engineIds());
        assertEquals(List.of("acme.studio.engine"), descriptor.studioEngineIds());
    }

    @Test
    void duplicateApiVersionsAreRejected() {
        DefinitionTypeDescriptor one = new DefinitionTypeDescriptor("acme.invoice/v1", "Invoice", null, Map.of());
        DefinitionTypeDescriptor two = new DefinitionTypeDescriptor("acme.invoice/v1", "InvoiceV2", null, Map.of());
        assertThrows(IllegalStateException.class,
                () -> DefinitionTypeRegistry.withDescriptors(List.of(one, two)));
    }

    @Test
    void descriptorTakesDeepImmutableSchemaSnapshot() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("name", Map.of("type", "string"));
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);

        DefinitionTypeDescriptor descriptor = new DefinitionTypeDescriptor("acme.customer/v1", "Customer", null, schema);
        properties.clear();

        assertTrue(descriptor.validate(Map.of("name", "Ada")).isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> descriptor.schema().put("type", "array"));
    }

    @Test
    void unknownApiVersionFailsExplicitly() {
        assertThrows(IllegalArgumentException.class,
                () -> DefinitionTypeRegistry.builtins().require("unknown.kind/v1"));
    }
}
