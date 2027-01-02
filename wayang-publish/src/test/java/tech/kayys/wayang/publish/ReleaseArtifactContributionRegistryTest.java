package tech.kayys.wayang.publish;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class ReleaseArtifactContributionRegistryTest {
    @Test
    void mergesTrustedContributionsDeterministically() {
        var snapshot = ReleaseArtifactContributionRegistry.from(List.of(
                provider("z-extension", Map.of("z.component", List.of("z-runtime")),
                        Map.of("z-runtime", List.of("wayang-runtime"))),
                provider("a-extension", Map.of("a.component", List.of("a-runtime")),
                        Map.of("a-runtime", List.of("wayang-runtime")))));

        assertEquals(List.of("a-runtime"), snapshot.componentArtifacts().get("a.component"));
        assertEquals(List.of("wayang-runtime"), snapshot.artifactDependencies().get("z-runtime"));
    }

    @Test
    void mergesRuntimeProviderArtifactContributions() {
        ReleaseArtifactContributionProvider provider = new ReleaseArtifactContributionProvider() {
            @Override
            public String providerId() {
                return "runtime-extension";
            }

            @Override
            public Map<String, List<String>> componentArtifacts() {
                return Map.of();
            }

            @Override
            public Map<String, List<String>> artifactDependencies() {
                return Map.of();
            }

            @Override
            public Map<String, List<String>> runtimeProviderArtifacts() {
                return Map.of("vendor-runtime", List.of("vendor-runtime-artifact"));
            }
        };

        var snapshot = ReleaseArtifactContributionRegistry.from(List.of(provider));
        assertEquals(List.of("vendor-runtime-artifact"),
                snapshot.runtimeProviderArtifacts().get("vendor-runtime"));
    }

    @Test
    void rejectsDuplicateProviderIds() {
        var first = provider("same", Map.of("one.component", List.of("one-runtime")), Map.of());
        var second = provider("same", Map.of("two.component", List.of("two-runtime")), Map.of());

        assertThrows(IllegalStateException.class,
                () -> ReleaseArtifactContributionRegistry.from(List.of(first, second)));
    }

    @Test
    void rejectsDuplicateContributionKeys() {
        var first = provider("first", Map.of("same.component", List.of("one-runtime")), Map.of());
        var second = provider("second", Map.of("same.component", List.of("two-runtime")), Map.of());

        assertThrows(IllegalStateException.class,
                () -> ReleaseArtifactContributionRegistry.from(List.of(first, second)));
    }

    @Test
    void acceptsHyphenatedCapabilitySegments() {
        var snapshot = ReleaseArtifactContributionRegistry.from(List.of(
                provider("extension.test", Map.of("wayang.endpoints.kafka-publish", List.of("wayang-kafka")),
                        Map.of("wayang-kafka", List.of("wayang-runtime")))));

        assertEquals(List.of("wayang-kafka"),
                snapshot.componentArtifacts().get("wayang.endpoints.kafka-publish"));
    }

    @Test
    void rejectsInvalidArtifactIdentifiers() {
        var invalid = provider("extension.test", Map.of("wayang.test.capability", List.of("../outside")), Map.of());

        assertThrows(IllegalStateException.class,
                () -> ReleaseArtifactContributionRegistry.from(List.of(invalid)));
    }

    @Test
    void rejectsComponentsWithoutArtifactRoots() {
        var invalid = provider("extension.test", Map.of("wayang.test.capability", List.of()), Map.of());

        assertThrows(IllegalStateException.class,
                () -> ReleaseArtifactContributionRegistry.from(List.of(invalid)));
    }

    private static ReleaseArtifactContributionProvider provider(String id,
            Map<String, List<String>> components, Map<String, List<String>> artifacts) {
        return new ReleaseArtifactContributionProvider() {
            @Override
            public String providerId() {
                return id;
            }

            @Override
            public Map<String, List<String>> componentArtifacts() {
                return components;
            }

            @Override
            public Map<String, List<String>> artifactDependencies() {
                return artifacts;
            }
        };
    }
}
