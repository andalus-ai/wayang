package tech.kayys.wayang.api.project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.WayangApi;
import tech.kayys.wayang.api.definition.CapabilityPackRegistry;
import tech.kayys.wayang.api.definition.DefinitionStore;
import tech.kayys.wayang.api.definition.DefinitionTypeDescriptor;
import tech.kayys.wayang.api.definition.DefinitionTypeRegistry;
import tech.kayys.wayang.api.definition.EngineAdapterDescriptor;
import tech.kayys.wayang.api.definition.EngineAdapterProvider;
import tech.kayys.wayang.api.definition.EngineAdapterRegistry;
import tech.kayys.wayang.api.definition.NodeDescriptor;
import tech.kayys.wayang.api.definition.NodeDescriptorProvider;
import tech.kayys.wayang.api.definition.NodeDescriptorRegistry;
import tech.kayys.wayang.api.run.EventBus;
import tech.kayys.wayang.api.project.ProjectStore;
import tech.kayys.wayang.runtime.WaitRegistry;
import tech.kayys.wayang.runtime.ComponentRegistry;
import tech.kayys.wayang.runtime.Profile;
import tech.kayys.wayang.api.run.ReferenceRunEngine;

class ReleaseProvenanceResolverTest {

    @Test
    void resolvesTypedDefinitionNodePackEngineAdapterAndRuntimeComponentFromTrustedProviders() {
        NodeDescriptor node = new NodeDescriptor("acme.storage/read", "1.2.0", "Read file",
                "storage", "acme-storage", null, Map.of("type", "object"), List.of(), Map.of(),
                List.of("wayang.bpmn.control-flow"));
        NodeDescriptorProvider nodeProvider = new NodeDescriptorProvider() {
            @Override public String id() { return "acme-storage"; }
            @Override public String capabilityPackVersion() { return "2.1.0"; }
            @Override public List<NodeDescriptor> nodeDescriptors() { return List.of(node); }
        };
        EngineAdapterProvider engineProvider = new EngineAdapterProvider() {
            @Override public String id() { return "acme-workflow"; }
            @Override public String version() { return "1.0.0"; }
            @Override public List<EngineAdapterDescriptor> adapters() {
                return List.of(new EngineAdapterDescriptor("acme.workflow.adapter", "1.4.0",
                        "acme-workflow", "acme.workflow", List.of("wayang.agent.invoke"), List.of("acme.workflow.runtime")));
            }
        };

        var definitionTypes = DefinitionTypeRegistry.withDescriptors(List.of(
                new DefinitionTypeDescriptor("acme.invoice/v1", "Invoice", null,
                        Map.of("type", "object", "required", List.of("invoiceNumber"),
                                "properties", Map.of("invoiceNumber", Map.of("type", "string"))),
                        List.of("acme.workflow"))));
        var store = new DefinitionStore.InMemory();
        var waits = new WaitRegistry.InMemory();
        var bus = new EventBus();
        var clock = Clock.systemUTC();
        var api = new WayangApi(store, new ProjectStore.InMemory(),
                new ReferenceRunEngine(store, waits, Map.of(), (spec, input) -> Map.of(), bus, clock),
                waits, bus, clock, definitionTypes);

        CapabilityPackRegistry packs = CapabilityPackRegistry.fromProviders(List.of(nodeProvider));
        NodeDescriptorRegistry nodes = NodeDescriptorRegistry.fromCapabilityPacks(packs);
        EngineAdapterRegistry adapters = EngineAdapterRegistry.fromProviders(List.of(engineProvider));
        Map<String, Object> bundle = new java.util.LinkedHashMap<>();
        bundle.put("definitions", List.of());
        bundle.put("typedDefinitions", List.of(Map.of(
                "apiVersion", "acme.invoice/v1",
                "id", "invoice-100",
                "document", Map.of("invoiceNumber", "INV-100",
                        "nodes", List.of(Map.of("typeId", "acme.storage/read"))))));
        bundle.put("requires", Map.of("secrets", List.of(), "config", List.of()));

        // the trusted domain pack that understands "acme.invoice/v1" documents: the resolver never interprets a document it has no extractor for
        var acmeExtractors = new tech.kayys.wayang.api.definition.DefinitionRequirementExtractorProvider() {
            @Override public String id() { return "acme-invoice"; }
            @Override public List<tech.kayys.wayang.api.definition.DefinitionRequirementExtractor> extractors() {
                return List.of(new tech.kayys.wayang.api.definition.DefinitionRequirementExtractor() {
                    @Override public String apiVersion() { return "acme.invoice/v1"; }
                    @Override public Extraction extract(Map<String, Object> document) {
                        List<NodeReference> refs = new java.util.ArrayList<>();
                        for (Object n : (List<?>) document.get("nodes")) {
                            refs.add(new NodeReference((String) ((Map<?, ?>) n).get("typeId"), null));
                        }
                        return new Extraction(refs);
                    }
                });
            }
        };
        var extractors = tech.kayys.wayang.api.definition.DefinitionRequirementExtractorRegistry.fromProviders(
                List.of(acmeExtractors));

        ReleaseProvenanceResolver.resolve(bundle, api, packs, nodes, adapters, ComponentRegistry.standard(Profile.FULL), extractors);

        Map<?, ?> provenance = (Map<?, ?>) bundle.get("provenance");
        assertEquals("resolved", provenance.get("inventoryStatus"));
        assertEquals("acme-storage", ((Map<?, ?>) ((List<?>) provenance.get("capabilityPacks")).get(0)).get("id"));
        assertEquals("acme.storage/read", ((Map<?, ?>) ((List<?>) provenance.get("nodeDescriptors")).get(0)).get("typeId"));
        assertEquals("acme.workflow.adapter", ((Map<?, ?>) ((List<?>) provenance.get("engineAdapters")).get(0)).get("id"));
        assertEquals(List.of("acme.workflow.runtime"), provenance.get("runtimeProviderIds"));
        assertEquals(List.of("wayang.agent.invoke", "wayang.bpmn.control-flow"),
                ((Map<?, ?>) bundle.get("requires")).get("runtimeComponents"));
        assertThrows(IllegalArgumentException.class,
                () -> ReleaseProvenanceResolver.resolve(new java.util.LinkedHashMap<>(
                                Map.of("definitions", List.of(), "typedDefinitions", List.of(
                                        Map.of("apiVersion", "acme.invoice/v1", "id", "invoice-100",
                                                "document", Map.of("invoiceNumber", "INV-100",
                                                        "nodes", List.of(Map.of("typeId", "acme.storage/read"))))))),
                        api, packs, nodes, adapters, ComponentRegistry.standard(Profile.INTEGRATION), extractors),
                "an adapter requiring an AGENT component must not resolve for an integration-only release");
        var unknownType = assertThrows(IllegalArgumentException.class,
                () -> ReleaseProvenanceResolver.resolve(new java.util.LinkedHashMap<>(
                                Map.of("definitions", List.of(), "typedDefinitions", List.of(
                                        Map.of("apiVersion", "acme.invoice/v1", "id", "invoice-100",
                                                "document", Map.of("invoiceNumber", "INV-100", "nodes", List.of()))))),
                        api, packs, nodes, adapters, ComponentRegistry.standard(Profile.FULL),
                        tech.kayys.wayang.api.definition.DefinitionRequirementExtractorRegistry.fromProviders(List.of())),
                "a definition type with no trusted extractor does not resolve");
        assertTrue(unknownType.getMessage().contains("acme.invoice/v1") && !unknownType.getMessage().contains("INV-100"), unknownType.getMessage());
        Map<?, ?> attributed = (Map<?, ?>) ((List<?>) provenance.get("definitionRequirements")).get(0);
        assertEquals("acme.invoice/v1:invoice-100", attributed.get("selector"));
        assertEquals(List.of("acme.storage/read"), attributed.get("nodeTypeIds"));
        assertEquals(List.of("acme.workflow.adapter"), attributed.get("engineAdapterIds"));
        assertEquals(List.of("acme.workflow.runtime"), attributed.get("runtimeProviderIds"));
        assertEquals(List.of("wayang.agent.invoke", "wayang.bpmn.control-flow"), attributed.get("componentRoots"));
    }
}
