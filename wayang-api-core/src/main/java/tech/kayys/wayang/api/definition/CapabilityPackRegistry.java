package tech.kayys.wayang.api.definition;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.ServiceLoader;

/**
 * Immutable catalog of trusted JVM capability-pack contributions.
 *
 * <p>This registry is built from server-side service providers, never from a
 * Studio manifest supplied by an imported workspace. Legacy providers without
 * an exact pack version remain discoverable but cannot satisfy an exact release
 * requirement.</p>
 */
public final class CapabilityPackRegistry {

    private static final java.util.regex.Pattern ID =
            java.util.regex.Pattern.compile("[a-z][a-z0-9.-]{0,63}");
    private static final java.util.regex.Pattern SEMVER =
            java.util.regex.Pattern.compile("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(?:-[0-9A-Za-z.-]+)?(?:\\+[0-9A-Za-z.-]+)?");

    private final Map<String, CapabilityPack> packs;

    private CapabilityPackRegistry(Collection<CapabilityPack> contributions) {
        Map<String, CapabilityPack> indexed = new LinkedHashMap<>();
        contributions.stream().filter(Objects::nonNull)
                .sorted(Comparator.comparing(CapabilityPack::id))
                .forEach(pack -> {
                    CapabilityPack previous = indexed.putIfAbsent(pack.id(), pack);
                    if (previous != null) {
                        throw new IllegalStateException("Duplicate capability pack id '" + pack.id() + "'");
                    }
                });
        Map<String, String> nodeOwners = new LinkedHashMap<>();
        indexed.values().forEach(pack -> pack.nodeDescriptors().forEach(descriptor -> {
            String previousOwner = nodeOwners.putIfAbsent(descriptor.typeId(), pack.id());
            if (previousOwner != null) {
                throw new IllegalStateException("Duplicate node type '" + descriptor.typeId()
                        + "' contributed by capability packs '" + previousOwner + "' and '" + pack.id() + "'");
            }
        }));
        this.packs = Map.copyOf(indexed);
    }

    public static CapabilityPackRegistry empty() {
        return new CapabilityPackRegistry(List.of());
    }

    /** Built-in BPMN capability pack, versioned with the built-in node descriptor contract. */
    public static CapabilityPackRegistry builtins() {
        return new CapabilityPackRegistry(List.of(new CapabilityPack("wayang-bpmn", "1.0.0",
                BpmnNodeDescriptorAdapter.descriptors())));
    }

    public static CapabilityPackRegistry fromProviders(Collection<? extends NodeDescriptorProvider> providers) {
        Objects.requireNonNull(providers, "providers");
        List<CapabilityPack> packs = new ArrayList<>();
        java.util.Set<String> providerIds = new java.util.LinkedHashSet<>();
        for (NodeDescriptorProvider provider : providers) {
            Objects.requireNonNull(provider, "provider");
            String id = requireId(provider.id(), "provider id");
            if (!providerIds.add(id)) {
                throw new IllegalStateException("Duplicate capability-pack provider id '" + id + "'");
            }
            String version = provider.capabilityPackVersion();
            if (version != null && !SEMVER.matcher(version).matches()) {
                throw new IllegalArgumentException("Capability pack '" + id + "' has an invalid semantic version: " + version);
            }
            List<NodeDescriptor> descriptors = provider.nodeDescriptors();
            if (descriptors == null) {
                throw new IllegalStateException("Capability-pack provider '" + id + "' returned null descriptors");
            }
            List<NodeDescriptor> owned = List.copyOf(descriptors);
            for (NodeDescriptor descriptor : owned) {
                Objects.requireNonNull(descriptor, "node descriptor");
                if (!id.equals(descriptor.capabilityPack())) {
                    throw new IllegalStateException("Node descriptor '" + descriptor.typeId()
                            + "' declares capability pack '" + descriptor.capabilityPack()
                            + "' but was contributed by '" + id + "'");
                }
            }
            packs.add(new CapabilityPack(id, version, owned));
        }
        return new CapabilityPackRegistry(packs);
    }

    public static CapabilityPackRegistry load() {
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        return load(context == null ? CapabilityPackRegistry.class.getClassLoader() : context);
    }

    public static CapabilityPackRegistry load(ClassLoader classLoader) {
        List<NodeDescriptorProvider> providers = new ArrayList<>();
        ServiceLoader.load(NodeDescriptorProvider.class, Objects.requireNonNull(classLoader, "classLoader"))
                .forEach(providers::add);
        List<CapabilityPack> all = new ArrayList<>(builtins().packs());
        all.addAll(fromProviders(providers).packs());
        return new CapabilityPackRegistry(all);
    }

    public Optional<CapabilityPack> find(String id) {
        return Optional.ofNullable(packs.get(id));
    }

    /** Resolve a pack only when its trusted provider declares the exact requested version. */
    public CapabilityPack require(String id, String version) {
        CapabilityPack pack = packs.get(id);
        if (pack == null) {
            throw new ResolutionException("Capability pack '" + id + "' is not installed in the trusted registry");
        }
        if (pack.version() == null) {
            throw new ResolutionException("Capability pack '" + id + "' has no exact version declaration");
        }
        if (!pack.version().equals(version)) {
            throw new ResolutionException("Capability pack '" + id + "' requires version '" + version
                    + "' but trusted registry provides '" + pack.version() + "'");
        }
        return pack;
    }

    public List<CapabilityPack> packs() {
        return packs.values().stream().sorted(Comparator.comparing(CapabilityPack::id)).toList();
    }

    private static String requireId(String value, String field) {
        if (value == null || !ID.matcher(value).matches()) {
            throw new IllegalArgumentException(field + " must be a lowercase capability-pack identifier");
        }
        return value;
    }

    public record CapabilityPack(String id, String version, List<NodeDescriptor> nodeDescriptors) {
        public CapabilityPack {
            requireId(id, "capability pack id");
            if (version != null && !SEMVER.matcher(version).matches()) {
                throw new IllegalArgumentException("Capability-pack version must be semantic version");
            }
            nodeDescriptors = Objects.requireNonNull(nodeDescriptors, "nodeDescriptors").stream()
                    .sorted(Comparator.comparing(NodeDescriptor::typeId)).toList();
            java.util.Set<String> typeIds = new java.util.LinkedHashSet<>();
            for (NodeDescriptor descriptor : nodeDescriptors) {
                Objects.requireNonNull(descriptor, "node descriptor");
                if (!id.equals(descriptor.capabilityPack())) {
                    throw new IllegalArgumentException("Node descriptor '" + descriptor.typeId()
                            + "' is not owned by capability pack '" + id + "'");
                }
                if (!typeIds.add(descriptor.typeId())) {
                    throw new IllegalArgumentException("Duplicate node type '" + descriptor.typeId()
                            + "' in capability pack '" + id + "'");
                }
            }
        }
    }

    public static final class ResolutionException extends IllegalArgumentException {
        public ResolutionException(String message) {
            super(message);
        }
    }
}
