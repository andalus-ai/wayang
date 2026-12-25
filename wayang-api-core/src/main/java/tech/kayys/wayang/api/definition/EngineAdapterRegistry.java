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

/** Immutable registry of trusted, versioned engine adapters and their runtime-component requirements. */
public final class EngineAdapterRegistry {

    private static final java.util.regex.Pattern ID =
            java.util.regex.Pattern.compile("[a-z][a-z0-9]*(?:[.-][a-z0-9]+)+");
    private static final java.util.regex.Pattern SEMVER =
            java.util.regex.Pattern.compile("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(?:-[0-9A-Za-z.-]+)?(?:\\+[0-9A-Za-z.-]+)?");

    private final Map<String, EngineAdapterDescriptor> adapters;

    private EngineAdapterRegistry(Collection<? extends EngineAdapterProvider> providers) {
        Map<String, EngineAdapterDescriptor> indexed = new LinkedHashMap<>();
        java.util.Set<String> providerIds = new java.util.LinkedHashSet<>();
        providers.stream().filter(Objects::nonNull)
                .sorted(Comparator.comparing(provider -> String.valueOf(provider.id())))
                .forEach(provider -> {
                    String providerId = requireId(provider.id(), "provider id");
                    if (!providerIds.add(providerId)) {
                        throw new IllegalStateException("Duplicate engine-adapter provider id '" + providerId + "'");
                    }
                    requireVersion(provider.version(), "provider version");
                    List<EngineAdapterDescriptor> contributed = provider.adapters();
                    if (contributed == null) {
                        throw new IllegalStateException("Engine-adapter provider '" + providerId + "' returned null adapters");
                    }
                    for (EngineAdapterDescriptor descriptor : contributed) {
                        Objects.requireNonNull(descriptor, "engine adapter");
                        if (!providerId.equals(descriptor.providerId())) {
                            throw new IllegalStateException("Engine adapter '" + descriptor.id()
                                    + "' declares provider '" + descriptor.providerId()
                                    + "' but was contributed by '" + providerId + "'");
                        }
                        EngineAdapterDescriptor previous = indexed.putIfAbsent(descriptor.id(), descriptor);
                        if (previous != null) {
                            throw new IllegalStateException("Duplicate engine adapter id '" + descriptor.id() + "'");
                        }
                    }
                });
        this.adapters = Map.copyOf(indexed);
    }

    public static EngineAdapterRegistry empty() {
        return new EngineAdapterRegistry(List.of());
    }

    public static EngineAdapterRegistry fromProviders(Collection<? extends EngineAdapterProvider> providers) {
        Objects.requireNonNull(providers, "providers");
        return new EngineAdapterRegistry(providers);
    }

    public static EngineAdapterRegistry load() {
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        return load(context == null ? EngineAdapterRegistry.class.getClassLoader() : context);
    }

    public static EngineAdapterRegistry load(ClassLoader classLoader) {
        List<EngineAdapterProvider> providers = new ArrayList<>();
        ServiceLoader.load(EngineAdapterProvider.class, Objects.requireNonNull(classLoader, "classLoader"))
                .forEach(providers::add);
        return fromProviders(providers);
    }

    public Optional<EngineAdapterDescriptor> find(String id) {
        return Optional.ofNullable(adapters.get(id));
    }

    public EngineAdapterDescriptor require(String id, String version) {
        EngineAdapterDescriptor adapter = adapters.get(id);
        if (adapter == null) {
            throw new ResolutionException("Engine adapter '" + id + "' is not installed in the trusted registry");
        }
        if (!adapter.version().equals(version)) {
            throw new ResolutionException("Engine adapter '" + id + "' requires version '" + version
                    + "' but trusted registry provides '" + adapter.version() + "'");
        }
        return adapter;
    }

    public List<EngineAdapterDescriptor> adapters() {
        return adapters.values().stream().sorted(Comparator.comparing(EngineAdapterDescriptor::id)).toList();
    }

    /** Trusted adapters implementing one canonical Studio engine id. */
    public List<EngineAdapterDescriptor> forEngineId(String engineId) {
        if (engineId == null || engineId.isBlank()) return List.of();
        return adapters.values().stream().filter(adapter -> adapter.engineId().equals(engineId))
                .sorted(Comparator.comparing(EngineAdapterDescriptor::id)).toList();
    }

    private static String requireId(String value, String field) {
        if (value == null || !ID.matcher(value).matches()) {
            throw new IllegalArgumentException(field + " must be a namespaced lowercase identifier");
        }
        return value;
    }

    private static void requireVersion(String value, String field) {
        if (value == null || !SEMVER.matcher(value).matches()) {
            throw new IllegalArgumentException(field + " must be a semantic version");
        }
    }

    public static final class ResolutionException extends IllegalArgumentException {
        public ResolutionException(String message) {
            super(message);
        }
    }
}
