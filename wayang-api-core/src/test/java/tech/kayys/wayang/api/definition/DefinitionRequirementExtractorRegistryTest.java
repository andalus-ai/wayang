package tech.kayys.wayang.api.definition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

class DefinitionRequirementExtractorRegistryTest {
    @Test
    void providerOwnsTypedAndLegacyNodeInterpretation() {
        var registry = DefinitionRequirementExtractorRegistry.fromProviders(List.of(new TestProvider("test.process.one", Set.of())));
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
                List.of(new TestProvider("test.process.one", Set.of()), new TestProvider("test.process.two", Set.of()))));
    }

    @Test
    void missingDomainExtractorFailsClosed() {
        var registry = DefinitionRequirementExtractorRegistry.fromProviders(List.of());
        assertThrows(IllegalArgumentException.class, () -> registry.require("acme.invoice/v1"));
    }

    @Test
    void profileFilteringRetainsOnlyProvidersEnabledByTargetProfile() {
        var registry = DefinitionRequirementExtractorRegistry.fromProviders(List.of(
                new TestProvider("test.process", Set.of()),
                new TestProvider("test.agent", Set.of("agent")),
                new TestProvider("test.dmn", Set.of("dmn"))));

        var agentic = registry.forProfileFeatures(Set.of("service", "agent", "eip"));
        assertEquals(Set.of("acme.process/v1", "acme.agent/v1"), agentic.apiVersions());
        assertThrows(IllegalArgumentException.class, () -> agentic.require("acme.decision/v1"));

        var automation = registry.forProfileFeatures(Set.of("service", "dmn", "human"));
        assertEquals(Set.of("acme.process/v1", "acme.decision/v1"), automation.apiVersions());
        assertThrows(IllegalArgumentException.class, () -> automation.require("acme.agent/v1"));
    }

    private static final class TestProvider implements DefinitionRequirementExtractorProvider {
        private final String id;
        private final Set<String> features;
        private TestProvider(String id, Set<String> features) { this.id = id; this.features = features; }
        @Override public String id() { return id; }
        @Override public Set<String> requiredProfileFeatures() { return features; }
        @Override public List<DefinitionRequirementExtractor> extractors() {
            String apiVersion = id.endsWith("agent") ? "acme.agent/v1"
                    : id.endsWith("dmn") ? "acme.decision/v1" : "acme.process/v1";
            return List.of(new StructuredDefinitionRequirementExtractor(apiVersion, true, true) {});
        }
    }
}
