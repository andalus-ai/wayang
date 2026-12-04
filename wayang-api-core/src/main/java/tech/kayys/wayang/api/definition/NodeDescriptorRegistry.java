package tech.kayys.wayang.api.definition;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.Set;

/**
 * Immutable cross-domain node descriptor registry. The registry supplies
 * discoverability and authoring contracts only; domain engines retain their
 * own graph validation and execution semantics.
 */
public final class NodeDescriptorRegistry {

    private final Map<String, NodeDescriptor> byTypeId;

    private NodeDescriptorRegistry(List<NodeDescriptor> descriptors) {
        Map<String, NodeDescriptor> indexed = new LinkedHashMap<>();
        for (NodeDescriptor descriptor : descriptors) {
            NodeDescriptor previous = indexed.putIfAbsent(descriptor.typeId(), descriptor);
            if (previous != null) {
                throw new IllegalStateException("Duplicate node type id '" + descriptor.typeId() + "'");
            }
        }
        this.byTypeId = Collections.unmodifiableMap(new LinkedHashMap<>(indexed));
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

    /** Loads trusted providers from the thread context class loader. */
    public static NodeDescriptorRegistry load() {
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        return load(context == null ? NodeDescriptorRegistry.class.getClassLoader() : context);
    }

    /** Loads providers from the supplied class loader and rejects collisions deterministically. */
    public static NodeDescriptorRegistry load(ClassLoader classLoader) {
        List<NodeDescriptor> all = new ArrayList<>(BpmnNodeDescriptorAdapter.descriptors());
        Set<String> providerIds = new LinkedHashSet<>();
        ServiceLoader.load(NodeDescriptorProvider.class, classLoader).forEach(provider -> {
            if (provider.id() == null || provider.id().isBlank()) {
                throw new IllegalStateException("Node descriptor provider id must not be blank");
            }
            if (!providerIds.add(provider.id())) {
                throw new IllegalStateException("Duplicate node descriptor provider id '" + provider.id() + "'");
            }
            List<NodeDescriptor> contributed = provider.nodeDescriptors();
            if (contributed == null) {
                throw new IllegalStateException("Node descriptor provider '" + provider.id() + "' returned null");
            }
            all.addAll(contributed);
        });
        return new NodeDescriptorRegistry(all);
    }

    public Optional<NodeDescriptor> find(String typeId) {
        return Optional.ofNullable(byTypeId.get(typeId));
    }

    public NodeDescriptor require(String typeId) {
        return find(typeId).orElseThrow(() -> new IllegalArgumentException("Unknown node type id '" + typeId + "'"));
    }

    public List<NodeDescriptor> descriptors() {
        return List.copyOf(byTypeId.values());
    }
}
