package tech.kayys.wayang.publish;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Versioned mapping from Wayang component contracts to the Maven modules that
 * provide them. This is packaging metadata, deliberately separate from the
 * runtime-neutral ComponentDescriptor SPI.
 *
 * <p>The catalog describes the current published Maven module graph. It does
 * not claim that the current runtime is feature-pruned: wayang-embed depends on
 * wayang-runtime, whose POM currently brings the BPMN, DMN, EIP and agent
 * modules transitively.</p>
 */
final class ReleaseArtifactCatalog {
    static final String GROUP_ID = "tech.kayys.wayang";

    record Artifact(String artifactId, String version, List<String> dependencies) {
        Artifact {
            if (artifactId == null || !artifactId.matches("[a-z][a-z0-9-]+")) {
                throw new IllegalArgumentException("Invalid Wayang artifact id: " + artifactId);
            }
            if (version == null || version.isBlank()) throw new IllegalArgumentException("Artifact version is required");
            dependencies = dependencies == null ? List.of() : dependencies.stream().sorted().distinct().toList();
        }
    }

    private static final Map<String, List<String>> COMPONENT_ARTIFACTS = Map.ofEntries(
            Map.entry("wayang.bpmn.control-flow", List.of("wayang-business-process")),
            Map.entry("wayang.service.connector", List.of("wayang-connectors")),
            Map.entry("wayang.eip.pipeline", List.of("wayang-integration")),
            Map.entry("wayang.dmn.decision", List.of("wayang-dmn")),
            Map.entry("wayang.agent.invoke", List.of("wayang-agent")),
            Map.entry("wayang.human.task", List.of("wayang-embed")),
            Map.entry("wayang.multimodal.image-generate", List.of("wayang-multimodal")),
            Map.entry("wayang.multimodal.comfyui", List.of("wayang-multimodal")),
            Map.entry("wayang.multimodal.transcribe", List.of("wayang-multimodal")),
            Map.entry("wayang.multimodal.speak", List.of("wayang-multimodal")),
            Map.entry("wayang.multimodal.describe", List.of("wayang-multimodal")),
            Map.entry("wayang.knowledge.rag-ingest", List.of("wayang-knowledge", "wayang-rag-pdf")),
            Map.entry("wayang.knowledge.rag-search", List.of("wayang-knowledge")),
            Map.entry("wayang.knowledge.rag-forget", List.of("wayang-knowledge")),
            Map.entry("wayang.knowledge.rag-list", List.of("wayang-knowledge")),
            Map.entry("wayang.knowledge.file-put", List.of("wayang-knowledge")),
            Map.entry("wayang.knowledge.file-fetch", List.of("wayang-knowledge")),
            Map.entry("wayang.knowledge.file-get", List.of("wayang-knowledge")),
            Map.entry("wayang.knowledge.file-list", List.of("wayang-knowledge")),
            Map.entry("wayang.knowledge.file-delete", List.of("wayang-knowledge")),
            Map.entry("wayang.knowledge.file-purge", List.of("wayang-knowledge")),
            Map.entry("wayang.endpoints.sql", List.of("wayang-endpoints")),
            Map.entry("wayang.endpoints.camel", List.of("wayang-endpoints")),
            Map.entry("wayang.endpoints.kafka-publish", List.of("wayang-endpoints-kafka")),
            Map.entry("wayang.endpoints.amqp-publish", List.of("wayang-endpoints-amqp")),
            Map.entry("wayang.endpoints.jms-send", List.of("wayang-endpoints-jms")),
            Map.entry("wayang.endpoints.ftp-list", List.of("wayang-endpoints-ftp")),
            Map.entry("wayang.endpoints.ftp-read", List.of("wayang-endpoints-ftp")),
            Map.entry("wayang.endpoints.ftp-write", List.of("wayang-endpoints-ftp")),
            Map.entry("wayang.endpoints.ftp-delete", List.of("wayang-endpoints-ftp")),
            Map.entry("wayang.endpoints.sftp-list", List.of("wayang-endpoints-sftp")),
            Map.entry("wayang.endpoints.sftp-read", List.of("wayang-endpoints-sftp")),
            Map.entry("wayang.endpoints.sftp-write", List.of("wayang-endpoints-sftp")),
            Map.entry("wayang.endpoints.sftp-delete", List.of("wayang-endpoints-sftp")),
            Map.entry("wayang.endpoints.fs-read", List.of("wayang-endpoints")),
            Map.entry("wayang.endpoints.fs-write", List.of("wayang-endpoints")),
            Map.entry("wayang.endpoints.fs-list", List.of("wayang-endpoints")),
            Map.entry("wayang.endpoints.fs-move", List.of("wayang-endpoints")),
            Map.entry("wayang.endpoints.fs-delete", List.of("wayang-endpoints")),
            Map.entry("wayang.mcp.openapi", List.of("wayang-mcp"))
    );

    /** Runtime providers are selected by trusted per-definition engineAdapterIds, not guessed from node names. */
    private static final Map<String, List<String>> RUNTIME_PROVIDER_ARTIFACTS = Map.of(
            "apache-camel-core", List.of("wayang-integration-camel")
    );

    private static final Map<String, List<String>> MODULE_DEPENDENCIES = Map.ofEntries(
            Map.entry("wayang-embed", List.of("wayang-runtime")),
            Map.entry("wayang-runtime", List.of("wayang-expression", "wayang-dmn", "wayang-business-process", "wayang-integration", "wayang-agent")),
            Map.entry("wayang-connectors", List.of("wayang-runtime")),
            Map.entry("wayang-multimodal", List.of("wayang-runtime", "wayang-connectors")),
            Map.entry("wayang-rag", List.of()),
            Map.entry("wayang-rag-pdf", List.of("wayang-rag")),
            Map.entry("wayang-knowledge", List.of("wayang-runtime", "wayang-connectors", "wayang-rag")),
            Map.entry("wayang-endpoints", List.of("wayang-runtime", "wayang-connectors")),
            Map.entry("wayang-endpoints-kafka", List.of("wayang-runtime")),
            Map.entry("wayang-endpoints-sftp", List.of("wayang-runtime")),
            Map.entry("wayang-endpoints-amqp", List.of("wayang-runtime")),
            Map.entry("wayang-endpoints-jms", List.of("wayang-runtime")),
            Map.entry("wayang-endpoints-ftp", List.of("wayang-runtime")),
            Map.entry("wayang-mcp", List.of("wayang-runtime", "wayang-connectors")),
            Map.entry("wayang-business-process", List.of("wayang-expression")),
            Map.entry("wayang-dmn", List.of("wayang-expression")),
            Map.entry("wayang-integration", List.of("wayang-expression")),
            Map.entry("wayang-agent", List.of("wayang-expression")),
            Map.entry("wayang-expression", List.of()),
            Map.entry("wayang-integration-camel", List.of("wayang-integration-ir", "wayang-integration-spi")),
            Map.entry("wayang-integration-ir", List.of()),
            Map.entry("wayang-integration-spi", List.of()),
            Map.entry("wayang-gamelan-worker", List.of("wayang-runtime", "wayang-embed"))
    );

    private static final ReleaseArtifactContributionRegistry.Snapshot EXTENSIONS =
            ReleaseArtifactContributionRegistry.discover(ReleaseArtifactCatalog.class.getClassLoader());

    static {
        EXTENSIONS.componentArtifacts().keySet().forEach(id -> {
            if (COMPONENT_ARTIFACTS.containsKey(id)) {
                throw new ExceptionInInitializerError("Extension cannot override built-in component artifact mapping: " + id);
            }
        });
        EXTENSIONS.artifactDependencies().keySet().forEach(id -> {
            if (MODULE_DEPENDENCIES.containsKey(id)) {
                throw new ExceptionInInitializerError("Extension cannot override built-in artifact dependency mapping: " + id);
            }
        });
        EXTENSIONS.runtimeProviderArtifacts().keySet().forEach(id -> {
            if (RUNTIME_PROVIDER_ARTIFACTS.containsKey(id)) {
                throw new ExceptionInInitializerError("Extension cannot override built-in runtime provider artifact mapping: " + id);
            }
        });
    }

    private ReleaseArtifactCatalog() {}

    static List<Artifact> resolve(Collection<String> componentIds, String version) {
        return resolve(componentIds, version, false);
    }

    static List<Artifact> resolve(Collection<String> componentIds, String version, boolean gamelan) {
        return resolve(componentIds, version, gamelan, List.of());
    }

    static List<Artifact> resolve(Collection<String> componentIds, String version, boolean gamelan,
            Collection<String> additionalRoots) {
        return resolve(componentIds, List.of(), version, gamelan, additionalRoots);
    }

    static List<Artifact> resolve(Collection<String> componentIds, Collection<String> runtimeProviderIds,
            String version, boolean gamelan, Collection<String> additionalRoots) {
        Objects.requireNonNull(componentIds, "componentIds");
        Objects.requireNonNull(runtimeProviderIds, "runtimeProviderIds");
        Objects.requireNonNull(additionalRoots, "additionalRoots");
        if (version == null || version.isBlank()) throw new IllegalArgumentException("Wayang artifact version is required");

        TreeSet<String> roots = new TreeSet<>();
        roots.add(gamelan ? "wayang-gamelan-worker" : "wayang-embed"); // Gamelan worker embeds the runtime; standalone uses the embedded entry point
        for (String componentId : componentIds) {
            List<String> mapped = componentArtifacts(componentId);
            if (mapped == null) {
                throw new IllegalArgumentException("No Maven artifact mapping is registered for component '" + componentId + "'");
            }
            roots.addAll(mapped);
        }
        for (String providerId : runtimeProviderIds) {
            List<String> mapped = runtimeProviderArtifacts(providerId);
            if (mapped == null) {
                throw new IllegalArgumentException("No Maven artifact mapping is registered for runtime provider '" + providerId + "'");
            }
            roots.addAll(mapped);
        }
        roots.addAll(additionalRoots);

        LinkedHashSet<String> ordered = new LinkedHashSet<>();
        Set<String> visiting = new LinkedHashSet<>();
        for (String root : roots) visit(root, ordered, visiting);

        return ordered.stream()
                .map(id -> new Artifact(id, version, artifactDependencies(id)))
                .sorted(Comparator.comparing(Artifact::artifactId))
                .toList();
    }

    private static List<String> componentArtifacts(String componentId) {
        List<String> builtIn = COMPONENT_ARTIFACTS.get(componentId);
        return builtIn != null ? builtIn : EXTENSIONS.componentArtifacts().get(componentId);
    }

    private static List<String> runtimeProviderArtifacts(String providerId) {
        List<String> builtIn = RUNTIME_PROVIDER_ARTIFACTS.get(providerId);
        return builtIn != null ? builtIn : EXTENSIONS.runtimeProviderArtifacts().get(providerId);
    }

    private static List<String> artifactDependencies(String artifactId) {
        List<String> builtIn = MODULE_DEPENDENCIES.get(artifactId);
        return builtIn != null ? builtIn : EXTENSIONS.artifactDependencies().get(artifactId);
    }

    private static void visit(String id, LinkedHashSet<String> ordered, Set<String> visiting) {
        if (ordered.contains(id)) return;
        List<String> dependencies = artifactDependencies(id);
        if (dependencies == null) throw new IllegalArgumentException("Artifact dependency is not catalogued: " + id);
        if (!visiting.add(id)) throw new IllegalArgumentException("Artifact dependency cycle: " + String.join(" -> ", visiting) + " -> " + id);
        for (String dependency : dependencies.stream().sorted().toList()) visit(dependency, ordered, visiting);
        visiting.remove(id);
        ordered.add(id);
    }

    static List<String> roots(Collection<String> componentIds, boolean gamelan) {
        return roots(componentIds, List.of(), gamelan);
    }

    static List<String> roots(Collection<String> componentIds, Collection<String> runtimeProviderIds, boolean gamelan) {
        TreeSet<String> roots = new TreeSet<>();
        roots.add(gamelan ? "wayang-gamelan-worker" : "wayang-embed");
        for (String componentId : componentIds) {
            List<String> mapped = componentArtifacts(componentId);
            if (mapped == null) throw new IllegalArgumentException("No Maven artifact mapping is registered for component '" + componentId + "'");
            roots.addAll(mapped);
        }
        for (String providerId : runtimeProviderIds) {
            List<String> mapped = runtimeProviderArtifacts(providerId);
            if (mapped == null) throw new IllegalArgumentException("No Maven artifact mapping is registered for runtime provider '" + providerId + "'");
            roots.addAll(mapped);
        }
        return List.copyOf(roots);
    }

    static List<String> mappedRuntimeProviderArtifacts(String providerId) {
        return runtimeProviderArtifacts(providerId);
    }

    /**
     * Adds only component/provider artifacts not already supplied transitively by the requested base roots.
     * The first root remains the application entry-point artifact for template compatibility.
     */
    static List<String> minimalPomRoots(Collection<String> componentIds, Collection<String> runtimeProviderIds,
            boolean gamelan, Collection<String> requestedRoots) {
        Objects.requireNonNull(componentIds, "componentIds");
        Objects.requireNonNull(runtimeProviderIds, "runtimeProviderIds");
        Objects.requireNonNull(requestedRoots, "requestedRoots");
        String base = gamelan ? "wayang-gamelan-worker" : "wayang-embed";
        LinkedHashSet<String> direct = new LinkedHashSet<>();
        direct.add(base);
        requestedRoots.stream().filter(root -> !base.equals(root)).forEach(direct::add);
        Set<String> closure = dependencyClosure(direct);

        TreeSet<String> selected = new TreeSet<>();
        for (String componentId : componentIds) {
            List<String> mapped = componentArtifacts(componentId);
            if (mapped == null) throw new IllegalArgumentException(
                    "No Maven artifact mapping is registered for component '" + componentId + "'");
            selected.addAll(mapped);
        }
        for (String providerId : runtimeProviderIds) {
            List<String> mapped = runtimeProviderArtifacts(providerId);
            if (mapped == null) throw new IllegalArgumentException(
                    "No Maven artifact mapping is registered for runtime provider '" + providerId + "'");
            selected.addAll(mapped);
        }
        for (String artifactId : selected) {
            if (closure.contains(artifactId)) continue;
            direct.add(artifactId);
            closure.addAll(dependencyClosure(List.of(artifactId)));
        }
        return List.copyOf(direct);
    }

    private static Set<String> dependencyClosure(Collection<String> roots) {
        LinkedHashSet<String> ordered = new LinkedHashSet<>();
        Set<String> visiting = new LinkedHashSet<>();
        for (String root : roots) visit(root, ordered, visiting);
        return new LinkedHashSet<>(ordered);
    }

    static List<String> mappedArtifacts(String componentId) {
        return componentArtifacts(componentId);
    }
}
