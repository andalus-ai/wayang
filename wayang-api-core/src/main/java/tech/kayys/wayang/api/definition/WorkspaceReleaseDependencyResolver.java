package tech.kayys.wayang.api.definition;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import tech.kayys.wayang.runtime.ComponentRegistry;

/**
 * Resolves domain-extracted requirements against trusted server registries.
 *
 * <p>Node and adapter descriptors are the authoritative source of their
 * runtime-component roots. Caller-supplied roots are additive requirements,
 * not a replacement for roots declared by the selected descriptors.</p>
 */
public final class WorkspaceReleaseDependencyResolver {

    private final NodeDescriptorRegistry nodes;
    private final CapabilityPackRegistry packs;
    private final EngineAdapterRegistry adapters;
    private final ComponentRegistry components;

    public WorkspaceReleaseDependencyResolver(NodeDescriptorRegistry nodes, CapabilityPackRegistry packs,
            EngineAdapterRegistry adapters, ComponentRegistry components) {
        this.nodes = Objects.requireNonNull(nodes, "nodes");
        this.packs = Objects.requireNonNull(packs, "packs");
        this.adapters = Objects.requireNonNull(adapters, "adapters");
        this.components = Objects.requireNonNull(components, "components");
    }

    /**
     * Resolve exact node/pack/adapter versions and the target profile's
     * dependency-first runtime-component closure.
     *
     * @param runtimeRoots additional trusted roots discovered by domain-specific
     *                     metadata; descriptor-owned roots are always included
     */
    public Resolution resolve(Collection<NodeRequirement> nodeRequirements,
            Collection<AdapterRequirement> adapterRequirements, Collection<String> runtimeRoots) {
        Map<String, NodeRequirement> nodeById = new TreeMap<>();
        if (nodeRequirements != null) {
            for (NodeRequirement requirement : nodeRequirements) {
                NodeRequirement value = Objects.requireNonNull(requirement, "node requirement");
                if (nodeById.putIfAbsent(value.typeId(), value) != null) {
                    throw new ResolutionException("Duplicate node requirement '" + value.typeId() + "'");
                }
            }
        }

        Map<String, AdapterRequirement> adapterById = new TreeMap<>();
        if (adapterRequirements != null) {
            for (AdapterRequirement requirement : adapterRequirements) {
                AdapterRequirement value = Objects.requireNonNull(requirement, "adapter requirement");
                if (adapterById.putIfAbsent(value.id(), value) != null) {
                    throw new ResolutionException("Duplicate engine-adapter requirement '" + value.id() + "'");
                }
            }
        }

        Set<String> packIds = new TreeSet<>();
        Set<String> componentRoots = new TreeSet<>();
        if (runtimeRoots != null) {
            for (String root : runtimeRoots) {
                if (root == null || root.isBlank()) {
                    throw new ResolutionException("Runtime component roots must not contain null or blank identifiers");
                }
                componentRoots.add(root.trim());
            }
        }

        List<ResolvedNode> resolvedNodes = new ArrayList<>();
        for (NodeRequirement requirement : nodeById.values()) {
            NodeDescriptor descriptor = nodes.require(requirement.typeId());
            if (!descriptor.descriptorVersion().equals(requirement.descriptorVersion())) {
                throw new ResolutionException("Node '" + requirement.typeId() + "' descriptor version mismatch");
            }
            if (!descriptor.capabilityPack().equals(requirement.capabilityPack())) {
                throw new ResolutionException("Node '" + requirement.typeId() + "' capability-pack ownership mismatch");
            }

            CapabilityPackRegistry.CapabilityPack pack = packs.require(
                    requirement.capabilityPack(), requirement.capabilityPackVersion());
            NodeDescriptor owned = pack.nodeDescriptors().stream()
                    .filter(candidate -> candidate.typeId().equals(requirement.typeId()))
                    .findFirst()
                    .orElseThrow(() -> new ResolutionException("Capability pack '" + pack.id()
                            + "' does not contribute node '" + requirement.typeId() + "'"));
            if (!owned.descriptorVersion().equals(requirement.descriptorVersion())) {
                throw new ResolutionException("Capability-pack descriptor version mismatch for '"
                        + requirement.typeId() + "'");
            }

            packIds.add(pack.id());
            resolvedNodes.add(new ResolvedNode(descriptor.typeId(), descriptor.descriptorVersion(),
                    pack.id(), pack.version()));
            componentRoots.addAll(descriptor.requiredRuntimeComponents());
        }

        List<ResolvedAdapter> resolvedAdapters = new ArrayList<>();
        Set<String> runtimeProviderIds = new TreeSet<>();
        for (AdapterRequirement requirement : adapterById.values()) {
            EngineAdapterDescriptor adapter;
            try {
                adapter = adapters.require(requirement.id(), requirement.version());
            } catch (EngineAdapterRegistry.ResolutionException e) {
                throw new ResolutionException(e.getMessage());
            }
            resolvedAdapters.add(new ResolvedAdapter(adapter.id(), adapter.version()));
            runtimeProviderIds.addAll(adapter.runtimeProviderIds());
            componentRoots.addAll(adapter.requiredRuntimeComponents());
        }

        var closure = components.resolve(componentRoots).stream()
                .map(component -> new ResolvedComponent(component.id(), component.version()))
                .toList();

        return new Resolution(List.copyOf(packIds),
                resolvedNodes.stream().sorted(Comparator.comparing(ResolvedNode::typeId)).toList(),
                resolvedAdapters.stream().sorted(Comparator.comparing(ResolvedAdapter::id)).toList(),
                closure, List.copyOf(runtimeProviderIds));
    }

    public record NodeRequirement(String typeId, String descriptorVersion,
            String capabilityPack, String capabilityPackVersion) {
        public NodeRequirement {
            check(typeId);
            check(descriptorVersion);
            check(capabilityPack);
            check(capabilityPackVersion);
        }
    }

    public record AdapterRequirement(String id, String version) {
        public AdapterRequirement {
            check(id);
            check(version);
        }
    }

    public record ResolvedNode(String typeId, String descriptorVersion,
            String capabilityPack, String capabilityPackVersion) {
    }

    public record ResolvedAdapter(String id, String version) {
    }

    public record ResolvedComponent(String id, String version) {
    }

    public record Resolution(List<String> capabilityPacks, List<ResolvedNode> nodeDescriptors,
            List<ResolvedAdapter> engineAdapters, List<ResolvedComponent> runtimeComponents,
            List<String> runtimeProviderIds) {
        public Resolution {
            capabilityPacks = List.copyOf(capabilityPacks);
            nodeDescriptors = List.copyOf(nodeDescriptors);
            engineAdapters = List.copyOf(engineAdapters);
            runtimeComponents = List.copyOf(runtimeComponents);
            runtimeProviderIds = List.copyOf(runtimeProviderIds);
        }

        public Resolution(List<String> capabilityPacks, List<ResolvedNode> nodeDescriptors,
                List<ResolvedAdapter> engineAdapters, List<ResolvedComponent> runtimeComponents) {
            this(capabilityPacks, nodeDescriptors, engineAdapters, runtimeComponents, List.of());
        }
    }

    private static void check(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Requirement fields must not be blank");
        }
    }

    public static final class ResolutionException extends IllegalArgumentException {
        public ResolutionException(String message) {
            super(message);
        }
    }
}