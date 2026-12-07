package tech.kayys.wayang.api.definition;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.Set;

/**
 * Immutable cross-domain node descriptor registry. The registry supplies
 * discoverability and authoring contracts only; domain engines retain their
 * own graph validation and execution semantics.
 */
public final class NodeDescriptorRegistry {

    private final Map<String, NodeDescriptor> byTypeId;
    private final Map<String, NodeDescriptor> byLegacyType;

    private NodeDescriptorRegistry(List<NodeDescriptor> descriptors) {
        Map<String, NodeDescriptor> indexed = new LinkedHashMap<>();
        for (NodeDescriptor descriptor : descriptors) {
            NodeDescriptor previous = indexed.putIfAbsent(descriptor.typeId(), descriptor);
            if (previous != null) {
                throw new IllegalStateException("Duplicate node type id '" + descriptor.typeId() + "'");
            }
        }
        Map<String, NodeDescriptor> legacy = new LinkedHashMap<>();
        for (NodeDescriptor descriptor : indexed.values()) {
            if (descriptor.legacyType() == null) continue;
            NodeDescriptor previous = legacy.putIfAbsent(descriptor.legacyType(), descriptor);
            if (previous != null) {
                throw new IllegalStateException("Duplicate legacy node type '" + descriptor.legacyType() + "'");
            }
        }
        this.byTypeId = Collections.unmodifiableMap(new LinkedHashMap<>(indexed));
        this.byLegacyType = Collections.unmodifiableMap(legacy);
    }

    /** Built-in descriptors adapted from the existing BPMN catalog. */
    public static NodeDescriptorRegistry builtins() {
        return new NodeDescriptorRegistry(BpmnNodeDescriptorAdapter.descriptors());
    }

    /** Registry with explicit contributions, useful for embedding and tests. */
    public static NodeDescriptorRegistry withDescriptors(List<NodeDescriptor> contributed) {
        List<NodeDescriptor> all = new ArrayList<>(BpmnNodeDescriptorAdapter.descriptors());
        all.addAll(contributed);
        return new NodeDescriptorRegistry(all);
    }

    /** Loads through the canonical capability-pack provider discovery path. */
    public static NodeDescriptorRegistry load() {
        return fromCapabilityPacks(CapabilityPackRegistry.load());
    }

    /** Loads through the canonical capability-pack provider discovery path. */
    public static NodeDescriptorRegistry load(ClassLoader classLoader) {
        return fromCapabilityPacks(CapabilityPackRegistry.load(classLoader));
    }

    /** Builds the node lookup view from already validated trusted capability packs. */
    public static NodeDescriptorRegistry fromCapabilityPacks(CapabilityPackRegistry packs) {
        Objects.requireNonNull(packs, "packs");
        List<NodeDescriptor> all = new ArrayList<>();
        packs.packs().forEach(pack -> all.addAll(pack.nodeDescriptors()));
        return new NodeDescriptorRegistry(all);
    }

    public Optional<NodeDescriptor> find(String typeId) {
        return Optional.ofNullable(byTypeId.get(typeId));
    }

    public NodeDescriptor require(String typeId) {
        return find(typeId).orElseThrow(() -> new IllegalArgumentException("Unknown node type id '" + typeId + "'"));
    }

    public Optional<NodeDescriptor> findLegacyType(String legacyType) {
        return Optional.ofNullable(byLegacyType.get(legacyType));
    }

    public NodeDescriptor requireLegacyType(String legacyType) {
        return findLegacyType(legacyType).orElseThrow(() ->
                new IllegalArgumentException("Unknown legacy node type '" + legacyType + "'"));
    }

    public List<NodeDescriptor> descriptors() {
        return List.copyOf(byTypeId.values());
    }
}
