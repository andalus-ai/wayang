package tech.kayys.wayang.api.definition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class DefinitionRequirementExtractorRegistryTest {
    @Test
    void builtInProcessExtractorOwnsLegacyAndTypedNodeInterpretation() {
        var registry = DefinitionRequirementExtractorRegistry.fromProviders(
                List.of(DefinitionRequirementExtractorRegistry.builtins()));
        var extracted = registry.require("wayang.process/v1").extract(Map.of(
                "nodes", List.of(Map.of("typeId", "acme.storage/read")),
                "elements", List.of(Map.of("type", "SERVICE_TASK"))));
        assertEquals(List.of(
                new DefinitionRequirementExtractor.NodeReference("acme.storage/read", null),
                new DefinitionRequirementExtractor.NodeReference(null, "SERVICE_TASK")), extracted.nodes());
    }

    @Test
    void duplicateApiVersionOwnershipIsRejected() {
        var first = provider("first", "acme.invoice/v1");
        var second = provider("second", "acme.invoice/v1");
        assertThrows(IllegalStateException.class,
                () -> DefinitionRequirementExtractorRegistry.fromProviders(List.of(first, second)));
    }

    @Test
    void missingDomainExtractorFailsClosed() {
        var registry = DefinitionRequirementExtractorRegistry.fromProviders(List.of());
        assertThrows(IllegalArgumentException.class, () -> registry.require("acme.invoice/v1"));
    }

    private static DefinitionRequirementExtractorProvider provider(String id, String apiVersion) {
        return new DefinitionRequirementExtractorProvider() {
            @Override public String id() { return id; }
            @Override public List<DefinitionRequirementExtractor> extractors() {
                return List.of(new DefinitionRequirementExtractor() {
                    @Override public String apiVersion() { return apiVersion; }
                    @Override public Extraction extract(Map<String, Object> document) { return new Extraction(List.of()); }
                });
            }
        };
    }
}
