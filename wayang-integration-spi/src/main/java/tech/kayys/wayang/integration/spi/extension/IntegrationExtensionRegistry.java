package tech.kayys.wayang.integration.spi.extension;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.TreeMap;

/** Immutable registry with deterministic discovery and fail-fast compatibility validation. */
public final class IntegrationExtensionRegistry {
    private final int wayangApiVersion;
    private final Map<String, IntegrationExtensionProvider> providers;

    public IntegrationExtensionRegistry(int wayangApiVersion,
            Collection<? extends IntegrationExtensionProvider> providers) {
        if (wayangApiVersion < 1) throw new IllegalArgumentException("wayangApiVersion must be positive");
        Objects.requireNonNull(providers, "providers");
        Map<String, IntegrationExtensionProvider> indexed = new TreeMap<>();
        for (IntegrationExtensionProvider provider : providers) {
            Objects.requireNonNull(provider, "providers must not contain null");
            IntegrationExtensionDescriptor descriptor = Objects.requireNonNull(
                    provider.descriptor(), "extension descriptor must not be null");
            if (!descriptor.supportsWayangApi(wayangApiVersion)) {
                throw new IllegalArgumentException("Extension " + descriptor.extensionId()
                        + " is incompatible with Wayang API " + wayangApiVersion);
            }
            IntegrationExtensionProvider previous = indexed.putIfAbsent(descriptor.extensionId(), provider);
            if (previous != null) {
                throw new IllegalArgumentException("Duplicate extension identifier: " + descriptor.extensionId());
            }
        }
        validateDependencies(indexed);
        this.wayangApiVersion = wayangApiVersion;
        this.providers = Collections.unmodifiableMap(indexed);
    }

    public static IntegrationExtensionRegistry discover(int wayangApiVersion, ClassLoader classLoader) {
        Objects.requireNonNull(classLoader, "classLoader");
        List<IntegrationExtensionProvider> discovered = new ArrayList<>();
        ServiceLoader.load(IntegrationExtensionProvider.class, classLoader).forEach(discovered::add);
        return new IntegrationExtensionRegistry(wayangApiVersion, discovered);
    }

    public static IntegrationExtensionRegistry discover(int wayangApiVersion) {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        return discover(wayangApiVersion, loader == null
                ? IntegrationExtensionRegistry.class.getClassLoader() : loader);
    }

    public int wayangApiVersion() { return wayangApiVersion; }

    public List<IntegrationExtensionDescriptor> descriptors() {
        return providers.values().stream().map(IntegrationExtensionProvider::descriptor).toList();
    }

    public List<IntegrationExtensionDescriptor> descriptors(ExtensionKind kind) {
        Objects.requireNonNull(kind, "kind");
        return providers.values().stream().map(IntegrationExtensionProvider::descriptor)
                .filter(descriptor -> descriptor.kinds().contains(kind)).toList();
    }

    public IntegrationExtensionProvider requireProvider(String extensionId) {
        String id = Identifier.require(extensionId, "extensionId");
        IntegrationExtensionProvider provider = providers.get(id);
        if (provider == null) throw new IllegalArgumentException("Unknown extension: " + id);
        return provider;
    }

    public boolean contains(String extensionId) {
        return extensionId != null && providers.containsKey(extensionId);
    }

    private static void validateDependencies(Map<String, IntegrationExtensionProvider> providers) {
        for (IntegrationExtensionProvider provider : providers.values()) {
            IntegrationExtensionDescriptor descriptor = provider.descriptor();
            for (ExtensionDependency dependency : descriptor.dependencies()) {
                IntegrationExtensionProvider required = providers.get(dependency.extensionId());
                if (required == null) {
                    if (!dependency.optional()) {
                        throw new IllegalArgumentException("Missing required extension dependency "
                                + dependency.extensionId() + " for " + descriptor.extensionId());
                    }
                    continue;
                }
                ExtensionVersion actual = ExtensionVersion.parse(required.descriptor().version());
                if (!dependency.accepts(actual)) {
                    throw new IllegalArgumentException("Incompatible extension dependency "
                            + dependency.extensionId() + " for " + descriptor.extensionId());
                }
            }
        }
    }
}
