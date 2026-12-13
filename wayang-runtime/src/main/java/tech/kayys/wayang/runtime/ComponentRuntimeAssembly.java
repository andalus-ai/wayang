package tech.kayys.wayang.runtime;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Startup boundary that assembles the selected component closure and its executable bindings.
 *
 * <p>This class only activates trusted extensions already visible to the supplied class loader.
 * It does not download artifacts, mutate class paths, or hot-load arbitrary plugin code.
 * Explicit lifecycle resources are retained by the returned runtime instance.</p>
 */
public final class ComponentRuntimeAssembly {

    private ComponentRuntimeAssembly() {
    }

    /** Discover profile-enabled extensions and activate the requested component closure. */
    public static RuntimeComponents activate(Profile profile, ClassLoader classLoader,
            Collection<String> requestedComponentIds) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(classLoader, "classLoader");
        Extensions extensions = Extensions.load(classLoader, profile);
        return activate(profile, extensions, requestedComponentIds);
    }

    /** Activate using an already constructed extension set (useful for embedded runtimes and tests). */
    public static RuntimeComponents activate(Profile profile, Extensions extensions,
            Collection<String> requestedComponentIds) {
        return activate(profile, extensions, requestedComponentIds, List.of(), List.of());
    }

    /**
     * Activate with explicit host-provided executor bindings and lifecycle resources.
     *
     * <p>Additional bindings are merged with profile-enabled extension bindings and
     * validated by the same catalog resolver. Resources are retained only when
     * activation succeeds; on any activation failure they are closed in reverse
     * order before the failure is propagated.</p>
     */
    public static RuntimeComponents activate(Profile profile, Extensions extensions,
            Collection<String> requestedComponentIds,
            Collection<ComponentExecutorCatalog.ComponentExecutorBinding> additionalBindings,
            Collection<? extends AutoCloseable> lifecycleResources) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(extensions, "extensions");
        Objects.requireNonNull(requestedComponentIds, "requestedComponentIds");
        Objects.requireNonNull(additionalBindings, "additionalBindings");
        Objects.requireNonNull(lifecycleResources, "lifecycleResources");

        List<AutoCloseable> ownedResources = List.copyOf(lifecycleResources);
        try {
            ComponentRegistry registry = ComponentRegistry.standard(profile, extensions);
            List<ComponentExecutorCatalog.ComponentExecutorBinding> bindings = new ArrayList<>(
                    extensions.componentExecutors());
            bindings.addAll(additionalBindings);
            ComponentExecutorCatalog catalog = ComponentExecutorCatalog.resolve(
                    registry, requestedComponentIds, bindings);
            return new RuntimeComponents(profile, extensions.ids(), catalog, ownedResources);
        } catch (RuntimeException | Error activationFailure) {
            closeAfterFailedActivation(ownedResources, activationFailure);
            throw activationFailure;
        }
    }

    private static void closeAfterFailedActivation(List<AutoCloseable> resources, Throwable primary) {
        for (int index = resources.size() - 1; index >= 0; index--) {
            try {
                resources.get(index).close();
            } catch (Exception cleanupFailure) {
                primary.addSuppressed(cleanupFailure);
            }
        }
    }

    /** Activated runtime view and owner of explicitly registered lifecycle resources. */
    public record RuntimeComponents(Profile profile, List<String> extensionIds,
            ComponentExecutorCatalog catalog, List<AutoCloseable> lifecycleResources)
            implements AutoCloseable {
        public RuntimeComponents(Profile profile, List<String> extensionIds,
                ComponentExecutorCatalog catalog) {
            this(profile, extensionIds, catalog, List.of());
        }

        public RuntimeComponents {
            Objects.requireNonNull(profile, "profile");
            extensionIds = List.copyOf(extensionIds);
            Objects.requireNonNull(catalog, "catalog");
            lifecycleResources = List.copyOf(lifecycleResources);
            if (catalog.profile() != profile) {
                throw new IllegalArgumentException("Activated component catalog profile does not match runtime profile");
            }
        }

        public ComponentExecutorRegistry executors() {
            return catalog.executors();
        }

        public List<String> componentIds() {
            return catalog.componentIds();
        }

        /** Close host resources in reverse registration order; continue after failures. */
        @Override
        public void close() throws Exception {
            Exception aggregate = null;
            for (int index = lifecycleResources.size() - 1; index >= 0; index--) {
                try {
                    lifecycleResources.get(index).close();
                } catch (Exception failure) {
                    if (aggregate == null) {
                        aggregate = new Exception("One or more runtime lifecycle resources failed to close");
                    }
                    aggregate.addSuppressed(failure);
                }
            }
            if (aggregate != null) {
                throw aggregate;
            }
        }
    }
}
