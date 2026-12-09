package tech.kayys.wayang.api.definition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class DefinitionRequirementExtractorRegistryTest {
    @Test
    void providerOwnsTypedAndLegacyNodeInterpretation() {
        var registry = DefinitionRequirementExtractorRegistry.fromProviders(List.of(new TestProvider("test.process")));
        var extracted = registry.require("acme.process/v1").extract(Map.of(
                "nodes", List.of(Map.of("typeId", "acme.storage/read")),
                "elements", List.of(Map.of("type", "SERVICE_TASK"))));
        assertEquals(List.of(
                new DefinitionRequirementExtractor.NodeReference("acme.storage/read", null),
                new DefinitionRequirementExtractor.NodeReference(null, "SERVICE_TASK")), extracted.nodes());
    }

    @Test
    void duplicateApiVersionOwnershipIsRejected() {
        assertThrows(IllegalStateException.class, () -> DefinitionRequirementExtractorRegistry.fromProviders(
                List.of(new TestProvider("test.process.one"), new TestProvider("test.process.two"))));
    }

    @Test
    void missingDomainExtractorFailsClosed() {
        var registry = DefinitionRequirementExtractorRegistry.fromProviders(List.of());
        assertThrows(IllegalArgumentException.class, () -> registry.require("acme.invoice/v1"));
    }

    private static final class TestProvider implements DefinitionRequirementExtractorProvider {
        private final String id;
        private TestProvider(String id) { this.id = id; }
        @Override public String id() { return id; }
        @Override public List<DefinitionRequirementExtractor> extractors() {
            return List.of(new StructuredDefinitionRequirementExtractor("acme.process/v1", true, true) {});
        }
    }
}
