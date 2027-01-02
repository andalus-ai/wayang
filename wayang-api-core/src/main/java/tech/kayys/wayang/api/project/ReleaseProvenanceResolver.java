package tech.kayys.wayang.api.project;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import tech.kayys.wayang.api.WayangApi;
import tech.kayys.wayang.api.definition.CapabilityPackRegistry;
import tech.kayys.wayang.api.definition.DefinitionKind;
import tech.kayys.wayang.api.definition.DefinitionRequirementExtractor;
import tech.kayys.wayang.api.definition.DefinitionRequirementExtractorRegistry;
import tech.kayys.wayang.api.definition.DefinitionTypeDescriptor;
import tech.kayys.wayang.api.definition.EngineAdapterDescriptor;
import tech.kayys.wayang.api.definition.EngineAdapterRegistry;
import tech.kayys.wayang.api.definition.NodeDescriptor;
import tech.kayys.wayang.api.definition.NodeDescriptorRegistry;
import tech.kayys.wayang.api.definition.Studio;
import tech.kayys.wayang.api.definition.WorkspaceReleaseDependencyResolver;
import tech.kayys.wayang.runtime.ComponentRegistry;
import tech.kayys.wayang.runtime.Profile;

/**
 * Resolves workspace document requirements against trusted server-side
 * definition, capability-pack, node-descriptor and engine-adapter registries.
 *
 * <p>Bundle-supplied provenance is never used as authority. This resolver
 * replaces the export scaffold from the current server registries and writes
 * only stable identities and exact versions into the release bundle.</p>
 */
public final class ReleaseProvenanceResolver {

    private ReleaseProvenanceResolver() {
    }

    public static void resolve(Map<String, Object> bundle, WayangApi api,
            CapabilityPackRegistry capabilityPacks, NodeDescriptorRegistry nodeDescriptors,
            EngineAdapterRegistry engineAdapters) {
        resolve(bundle, api, capabilityPacks, nodeDescriptors, engineAdapters,
                ComponentRegistry.standard(Profile.FULL));
    }

    /** Resolves the same domain inventory against the target profile's trusted runtime component catalog. */
    public static void resolve(Map<String, Object> bundle, WayangApi api,
            CapabilityPackRegistry capabilityPacks, NodeDescriptorRegistry nodeDescriptors,
            EngineAdapterRegistry engineAdapters, ComponentRegistry components) {
        resolve(bundle, api, capabilityPacks, nodeDescriptors, engineAdapters, components, DefinitionRequirementExtractorRegistry.load());
    }

    /**
     * As above with the trusted domain extractors given instead of discovered, for a server that composes its own set and for tests: every
     * definition type in the bundle needs one, or the resolution fails naming the type.
     */
    public static void resolve(Map<String, Object> bundle, WayangApi api,
            CapabilityPackRegistry capabilityPacks, NodeDescriptorRegistry nodeDescriptors,
            EngineAdapterRegistry engineAdapters, ComponentRegistry components, DefinitionRequirementExtractorRegistry extractors) {
        java.util.Objects.requireNonNull(extractors, "extractors");
        java.util.Objects.requireNonNull(bundle, "bundle");
        java.util.Objects.requireNonNull(api, "api");
        java.util.Objects.requireNonNull(capabilityPacks, "capabilityPacks");
        java.util.Objects.requireNonNull(nodeDescriptors, "nodeDescriptors");
        java.util.Objects.requireNonNull(engineAdapters, "engineAdapters");
        java.util.Objects.requireNonNull(components, "components");

        Map<String, CapabilityPackRegistry.CapabilityPack> packs = new TreeMap<>();
        Map<String, NodeDescriptor> nodes = new TreeMap<>();
        Map<String, EngineAdapterDescriptor> adapters = new TreeMap<>();
        Set<String> runtimeComponents = new TreeSet<>();
        List<Map<String, Object>> definitionRequirements = new ArrayList<>();

        for (Object raw : list(bundle.get("definitions"), "definitions")) {
            if (!(raw instanceof Map<?, ?> entry)
                    || !(entry.get("kind") instanceof String kindName)
                    || !(entry.get("document") instanceof Map<?, ?> document)) {
                throw new IllegalArgumentException("A workspace definition is malformed during provenance resolution");
            }
            DefinitionKind kind;
            try {
                kind = DefinitionKind.parse(kindName);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("Unknown workspace definition kind '" + kindName + "'");
            }
            DefinitionTypeDescriptor type = api.definitionType(kind)
                    .orElseThrow(() -> new IllegalArgumentException("No trusted definition descriptor for " + kind));
            RequirementInventory local = new RequirementInventory();
            collectEngineAdapters(type, engineAdapters, adapters, runtimeComponents, local);
            collectExtractedNodes(extractors.require(type.apiVersion()).extract(stringMap(document)),
                    nodeDescriptors, capabilityPacks, packs, nodes, runtimeComponents, local);
            definitionRequirements.add(local.document(kind.name() + ":" + String.valueOf(entry.get("id"))));
        }

        for (Object raw : list(bundle.get("typedDefinitions"), "typedDefinitions")) {
            if (!(raw instanceof Map<?, ?> entry)
                    || !(entry.get("apiVersion") instanceof String apiVersion)
                    || !(entry.get("document") instanceof Map<?, ?> document)) {
                throw new IllegalArgumentException("A typed workspace definition is malformed during provenance resolution");
            }
            DefinitionTypeDescriptor type = api.definitionType(apiVersion)
                    .orElseThrow(() -> new IllegalArgumentException("Definition type '" + apiVersion + "' is not registered on this server"));
            if (!(entry.get("id") instanceof String definitionId) || definitionId.isBlank()) {
                throw new IllegalArgumentException("Typed definition '" + apiVersion + "' has no stable id");
            }
            Object documentId = document.get("id");
            if (documentId != null && !definitionId.equals(String.valueOf(documentId))) {
                throw new IllegalArgumentException("Typed definition '" + apiVersion + ":" + definitionId
                        + "' document id does not match its published selector");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> executable = Studio.executable((Map<String, Object>) document);
            List<String> schemaErrors = type.validate(executable);
            if (!schemaErrors.isEmpty()) {
                throw new IllegalArgumentException("Typed definition '" + apiVersion + ":" + definitionId
                        + "' no longer satisfies its trusted schema: " + schemaErrors);
            }
            RequirementInventory local = new RequirementInventory();
            collectEngineAdapters(type, engineAdapters, adapters, runtimeComponents, local);
            collectExtractedNodes(extractors.require(apiVersion).extract(stringMap(document)),
                    nodeDescriptors, capabilityPacks, packs, nodes, runtimeComponents, local);
            definitionRequirements.add(local.document(apiVersion + ":" + String.valueOf(entry.get("id"))));
        }

        definitionRequirements.sort(java.util.Comparator.comparing(item -> String.valueOf(item.get("selector"))));

        // The shared resolver is the single authority for exact trusted versions and profile-aware
        // component closure. Domain extraction above supplies requirements; it does not decide
        // whether a target runtime can actually provide them.
        List<WorkspaceReleaseDependencyResolver.NodeRequirement> nodeRequirements = nodes.values().stream()
                .map(node -> {
                    CapabilityPackRegistry.CapabilityPack pack = packs.get(node.capabilityPack());
                    return new WorkspaceReleaseDependencyResolver.NodeRequirement(node.typeId(),
                            node.descriptorVersion(), pack.id(), pack.version());
                }).toList();
        List<WorkspaceReleaseDependencyResolver.AdapterRequirement> adapterRequirements = adapters.values().stream()
                .map(adapter -> new WorkspaceReleaseDependencyResolver.AdapterRequirement(
                        adapter.id(), adapter.version())).toList();
        WorkspaceReleaseDependencyResolver.Resolution resolution =
                new WorkspaceReleaseDependencyResolver(nodeDescriptors, capabilityPacks, engineAdapters, components)
                        .resolve(nodeRequirements, adapterRequirements, runtimeComponents);
        runtimeComponents.clear();
        resolution.runtimeComponents().forEach(component -> runtimeComponents.add(component.id()));

        List<Map<String, Object>> packEntries = packs.values().stream()
                .map(pack -> Map.<String, Object>of("id", pack.id(), "version", pack.version())).toList();
        List<Map<String, Object>> nodeEntries = nodes.values().stream()
                .map(node -> {
                    CapabilityPackRegistry.CapabilityPack pack = packs.get(node.capabilityPack());
                    return Map.<String, Object>of("typeId", node.typeId(),
                            "descriptorVersion", node.descriptorVersion(),
                            "capabilityPack", pack.id(), "capabilityPackVersion", pack.version());
                }).toList();
        List<Map<String, Object>> adapterEntries = adapters.values().stream()
                .map(adapter -> Map.<String, Object>of("id", adapter.id(), "version", adapter.version())).toList();

        Map<String, Object> provenance = new LinkedHashMap<>();
        provenance.put("inventoryStatus", packEntries.isEmpty() && nodeEntries.isEmpty() && adapterEntries.isEmpty()
                ? "not-resolved" : "resolved");
        provenance.put("capabilityPacks", packEntries);
        provenance.put("nodeDescriptors", nodeEntries);
        provenance.put("engineAdapters", adapterEntries);
        provenance.put("runtimeProviderIds", resolution.runtimeProviderIds());
        provenance.put("definitionRequirements", definitionRequirements);
        bundle.put("provenance", provenance);

        Map<String, Object> requires = new LinkedHashMap<>();
        if (bundle.get("requires") instanceof Map<?, ?> existing) {
            existing.forEach((key, value) -> requires.put(String.valueOf(key), value));
        }
        requires.put("runtimeComponents", List.copyOf(runtimeComponents));
        bundle.put("requires", requires);
    }

    private static void collectEngineAdapters(DefinitionTypeDescriptor type, EngineAdapterRegistry registry,
            Map<String, EngineAdapterDescriptor> adapters, Set<String> runtimeComponents, RequirementInventory local) {
        for (String engineId : type.engineIds()) {
            List<EngineAdapterDescriptor> matches = registry.forEngineId(engineId);
            if (matches.isEmpty()) {
                throw new IllegalArgumentException("Definition type '" + type.apiVersion()
                        + "' declares engine '" + engineId + "' but no trusted engine adapter is installed");
            }
            if (matches.size() != 1) {
                throw new IllegalArgumentException("Engine '" + engineId + "' resolves to multiple trusted adapters: "
                        + matches.stream().map(EngineAdapterDescriptor::id).toList());
            }
            EngineAdapterDescriptor adapter = matches.getFirst();
            EngineAdapterDescriptor previous = adapters.putIfAbsent(adapter.id(), adapter);
            if (previous != null && !previous.version().equals(adapter.version())) {
                throw new IllegalArgumentException("Conflicting versions for engine adapter '" + adapter.id() + "'");
            }
            runtimeComponents.addAll(adapter.requiredRuntimeComponents());
            local.engineAdapterIds.add(adapter.id());
            local.runtimeProviderIds.addAll(adapter.runtimeProviderIds());
            local.componentRoots.addAll(adapter.requiredRuntimeComponents());
        }
    }

    private static void collectExtractedNodes(DefinitionRequirementExtractor.Extraction extraction,
            NodeDescriptorRegistry nodes, CapabilityPackRegistry packs,
            Map<String, CapabilityPackRegistry.CapabilityPack> packEntries,
            Map<String, NodeDescriptor> nodeEntries, Set<String> runtimeComponents, RequirementInventory local) {
        for (DefinitionRequirementExtractor.NodeReference reference : extraction.nodes()) {
            NodeDescriptor descriptor = reference.typeId() != null
                    ? nodes.require(reference.typeId())
                    : nodes.requireLegacyType(reference.legacyType().toUpperCase(java.util.Locale.ROOT));
            addNode(descriptor, packs, packEntries, nodeEntries, runtimeComponents, local);
        }
    }

    private static Map<String, Object> stringMap(Map<?, ?> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (!(key instanceof String name)) {
                throw new IllegalArgumentException("Definition document keys must be strings");
            }
            result.put(name, value);
        });
        return result;
    }

    private static void addNode(NodeDescriptor node, CapabilityPackRegistry packs,
            Map<String, CapabilityPackRegistry.CapabilityPack> packEntries, Map<String, NodeDescriptor> nodeEntries,
            Set<String> runtimeComponents, RequirementInventory local) {
        CapabilityPackRegistry.CapabilityPack pack = packs.find(node.capabilityPack())
                .orElseThrow(() -> new IllegalArgumentException("Node '" + node.typeId()
                        + "' belongs to capability pack '" + node.capabilityPack() + "' which is not installed"));
        if (pack.version() == null) {
            throw new IllegalArgumentException("Capability pack '" + pack.id() + "' has no exact version declaration");
        }
        if (pack.nodeDescriptors().stream().noneMatch(candidate -> candidate.typeId().equals(node.typeId())
                && candidate.descriptorVersion().equals(node.descriptorVersion()))) {
            throw new IllegalArgumentException("Node descriptor '" + node.typeId()
                    + "' is not owned by the trusted capability-pack version '" + pack.version() + "'");
        }
        packEntries.put(pack.id(), pack);
        nodeEntries.put(node.typeId(), node);
        runtimeComponents.addAll(node.requiredRuntimeComponents());
        local.nodeTypeIds.add(node.typeId());
        local.componentRoots.addAll(node.requiredRuntimeComponents());
    }

    private static final class RequirementInventory {
        private final Set<String> nodeTypeIds = new TreeSet<>();
        private final Set<String> engineAdapterIds = new TreeSet<>();
        private final Set<String> componentRoots = new TreeSet<>();
        private final Set<String> runtimeProviderIds = new TreeSet<>();

        private Map<String, Object> document(String selector) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("selector", selector);
            entry.put("nodeTypeIds", List.copyOf(nodeTypeIds));
            entry.put("engineAdapterIds", List.copyOf(engineAdapterIds));
            entry.put("componentRoots", List.copyOf(componentRoots));
            entry.put("runtimeProviderIds", List.copyOf(runtimeProviderIds));
            return entry;
        }
    }

    private static List<?> list(Object value, String field) {
        if (value == null) return List.of();
        if (value instanceof List<?> list) return list;
        throw new IllegalArgumentException("Workspace " + field + " must be an array");
    }
}
