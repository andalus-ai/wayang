package tech.kayys.wayang.publish;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.TreeMap;

/**
 * Immutable, deterministic snapshot of trusted release artifact contributions.
 * It deliberately does not load providers from a workspace or downloaded
 * application package.
 */
final class ReleaseArtifactContributionRegistry {
    record Snapshot(Map<String, List<String>> componentArtifacts,
            Map<String, List<String>> artifactDependencies) {
        Snapshot {
            componentArtifacts = immutable(componentArtifacts);
            artifactDependencies = immutable(artifactDependencies);
        }

        private static Map<String, List<String>> immutable(Map<String, List<String>> source) {
            Map<String, List<String>> copy = new TreeMap<>();
            source.forEach((key, value) -> copy.put(key, value.stream().sorted().distinct().toList()));
            return Map.copyOf(copy);
        }
    }

    private ReleaseArtifactContributionRegistry() {
    }

    static Snapshot discover(ClassLoader classLoader) {
        Objects.requireNonNull(classLoader, "classLoader");
        List<ReleaseArtifactContributionProvider> providers = new ArrayList<>();
        ServiceLoader.load(ReleaseArtifactContributionProvider.class, classLoader).forEach(providers::add);
        return from(providers);
    }

    static Snapshot from(Iterable<ReleaseArtifactContributionProvider> contributions) {
        List<ReleaseArtifactContributionProvider> providers = new ArrayList<>();
        contributions.forEach(providers::add);
        providers.sort(Comparator.comparing(ReleaseArtifactContributionProvider::providerId,
                Comparator.nullsFirst(String::compareTo)));

        Map<String, List<String>> components = new LinkedHashMap<>();
        Map<String, List<String>> artifacts = new LinkedHashMap<>();
        java.util.Set<String> providerIds = new java.util.HashSet<>();
        for (ReleaseArtifactContributionProvider provider : providers) {
            String id = provider.providerId();
            if (id == null || !id.matches("[a-zA-Z0-9][a-zA-Z0-9._-]{0,127}")) {
                throw new IllegalStateException("Invalid release artifact provider ID: " + id);
            }
            if (!providerIds.add(id)) throw new IllegalStateException("Duplicate release artifact provider: " + id);
            merge(components, provider.componentArtifacts(), "component");
            merge(artifacts, provider.artifactDependencies(), "artifact");
        }
        return new Snapshot(components, artifacts);
    }

    private static void merge(Map<String, List<String>> target, Map<String, List<String>> additions, String kind) {
        if (additions == null) throw new IllegalStateException("Release artifact provider returned null " + kind + " contributions");
        additions.forEach((key, value) -> {
            if (key == null || key.isBlank() || value == null) {
                throw new IllegalStateException("Invalid " + kind + " contribution");
            }
            if (target.putIfAbsent(key, List.copyOf(value)) != null) {
                throw new IllegalStateException("Duplicate release " + kind + " contribution: " + key);
            }
        });
    }
}
