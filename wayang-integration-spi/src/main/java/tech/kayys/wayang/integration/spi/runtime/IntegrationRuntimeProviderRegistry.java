package tech.kayys.wayang.integration.spi.runtime;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.TreeMap;

/**
 * Deterministic registry for trusted Integration Runtime providers.
 *
 * <p>Discovery is limited to providers visible to the supplied class loader. It does not
 * load classes named by an Integration Definition or resolve arbitrary plugin coordinates.
 * Extension installation and dependency verification belong to the deployment/publishing
 * boundary, not to this runtime SPI.
 */
public final class IntegrationRuntimeProviderRegistry {
    private final Map<String, IntegrationRuntimeProvider> providers;

    /**
     * Creates a registry from providers explicitly supplied by trusted application wiring.
     * Duplicate provider identifiers fail construction rather than depending on discovery order.
     */
    public IntegrationRuntimeProviderRegistry(
            Collection<? extends IntegrationRuntimeProvider> providers) {
        Objects.requireNonNull(providers, "providers must not be null");
        Map<String, IntegrationRuntimeProvider> indexed = new TreeMap<>();
        for (IntegrationRuntimeProvider provider : providers) {
            Objects.requireNonNull(provider, "providers must not contain null");
            String providerId = validateProviderId(provider.providerId());
            IntegrationRuntimeProvider previous = indexed.putIfAbsent(providerId, provider);
            if (previous != null) {
                throw new IllegalStateException("Duplicate Integration Runtime provider id: " + providerId);
            }
        }
        this.providers = Collections.unmodifiableMap(indexed);
    }

    /** Discovers trusted providers using Java ServiceLoader and the supplied class loader. */
    public static IntegrationRuntimeProviderRegistry discover(ClassLoader classLoader) {
        Objects.requireNonNull(classLoader, "classLoader must not be null");
        List<IntegrationRuntimeProvider> discovered = new ArrayList<>();
        ServiceLoader.load(IntegrationRuntimeProvider.class, classLoader).forEach(discovered::add);
        return new IntegrationRuntimeProviderRegistry(discovered);
    }

    /** Uses the thread context loader, falling back to this SPI's loader. */
    public static IntegrationRuntimeProviderRegistry discover() {
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        return discover(context == null
                ? IntegrationRuntimeProviderRegistry.class.getClassLoader()
                : context);
    }

    public List<String> providerIds() {
        return List.copyOf(providers.keySet());
    }

    public boolean contains(String providerId) {
        return providerId != null && providers.containsKey(providerId);
    }

    public IntegrationRuntimeProvider requireProvider(String providerId) {
        String validated = validateProviderId(providerId);
        IntegrationRuntimeProvider provider = providers.get(validated);
        if (provider == null) {
            throw new IllegalArgumentException("Unknown Integration Runtime provider: " + validated);
        }
        return provider;
    }

    /**
     * Creates a runtime through a registered provider and validates the provider's result
     * before returning it to the application lifecycle.
     */
    public IntegrationRuntime create(String providerId, RuntimeConfiguration configuration) {
        Objects.requireNonNull(configuration, "configuration must not be null");
        IntegrationRuntime runtime = Objects.requireNonNull(
                requireProvider(providerId).create(configuration),
                "Integration Runtime provider returned null");
        try {
            Objects.requireNonNull(runtime.descriptor(), "Integration Runtime descriptor must not be null");
            return runtime;
        } catch (RuntimeException invalidRuntime) {
            try {
                runtime.close();
            } catch (RuntimeException closeFailure) {
                invalidRuntime.addSuppressed(closeFailure);
            }
            throw new IllegalStateException(
                    "Integration Runtime provider returned an invalid runtime: " + providerId,
                    invalidRuntime);
        }
    }

    private static String validateProviderId(String providerId) {
        if (providerId == null || !providerId.matches("[a-z0-9][a-z0-9._-]{0,127}")) {
            throw new IllegalArgumentException(
                    "providerId must be a lowercase identifier containing 1-128 letters, digits, '.', '_' or '-'");
        }
        return providerId;
    }
}
