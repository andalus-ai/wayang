package tech.kayys.wayang.publish;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class ReleaseArtifactCatalogTest {

    @Test
    void resolvesAStableTransitiveClosureFromTheEmbeddedEntryPoint() {
        var first = ReleaseArtifactCatalog.resolve(List.of("wayang.service.connector", "wayang.agent.invoke"), "0.0.1");
        var second = ReleaseArtifactCatalog.resolve(List.of("wayang.agent.invoke", "wayang.service.connector"), "0.0.1");

        assertEquals(first, second);
        var ids = first.stream().map(ReleaseArtifactCatalog.Artifact::artifactId).toList();
        assertTrue(ids.containsAll(List.of("wayang-embed", "wayang-runtime", "wayang-connectors",
                "wayang-agent", "wayang-expression", "wayang-dmn", "wayang-business-process", "wayang-integration")));
    }

    @Test
    void includesCamelRuntimeOnlyWhenTheStudioDefinitionRequiresItsProvider() {
        var base = ReleaseArtifactCatalog.resolve(List.of("wayang.bpmn.control-flow"), "0.0.1");
        assertFalse(base.stream().anyMatch(a -> a.artifactId().equals("wayang-integration-camel")));

        var withCamel = ReleaseArtifactCatalog.resolve(List.of("wayang.bpmn.control-flow"),
                List.of("apache-camel-core"), "0.0.1", false, List.of());
        var ids = withCamel.stream().map(ReleaseArtifactCatalog.Artifact::artifactId).toList();
        assertTrue(ids.containsAll(List.of("wayang-integration-camel",
                "wayang-integration-ir", "wayang-integration-spi")));

        var pomRoots = ReleaseArtifactCatalog.minimalPomRoots(List.of("wayang.bpmn.control-flow"),
                List.of("apache-camel-core"), false, List.of("wayang-embed"));
        assertEquals(List.of("wayang-embed", "wayang-integration-camel"), pomRoots);
    }

    @Test
    void refusesUnmappedExtensionComponentsInsteadOfProducingAnIncompleteLock() {
        var error = assertThrows(IllegalArgumentException.class,
                () -> ReleaseArtifactCatalog.resolve(List.of("vendor.custom.connector"), "0.0.1"));
        assertTrue(error.getMessage().contains("No Maven artifact mapping"));
    }

    @Test
    void gamelanUsesTheWorkerAsItsArtifactRoot() {
        var roots = ReleaseArtifactCatalog.roots(List.of("wayang.bpmn.control-flow"), true);
        assertEquals(List.of("wayang-business-process", "wayang-gamelan-worker"), roots);
    }
}
