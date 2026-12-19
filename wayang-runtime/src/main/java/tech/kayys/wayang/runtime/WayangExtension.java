package tech.kayys.wayang.runtime;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Extension point, discovered with {@link java.util.ServiceLoader}. An extension contributes connectors, trigger
 * pollers, webhook providers and handlers for custom executor types (use a SERVICE_TASK with
 * {@code executorType} in its config) without touching Wayang itself. Names must not collide with built-ins or
 * other extensions; collisions fail at start-up.
 */
public interface WayangExtension {

    /** Stable identifier, used in diagnostics. */
    String id();

    /** Features that must be enabled in the profile for this extension to load; empty means always. */
    default Set<Profile.Feature> requires() {
        return Set.of();
    }

    default Map<String, ServiceHandler.Connector> connectors() {
        return Map.of();
    }

    /**
     * Authoring metadata for the connectors this extension adds (label, category, a starting tool), shown in the tool pickers of the
     * Studio. Optional: a connector without it is still listed by name. Only types this extension registers as connectors are shown.
     */
    default List<ToolType> toolTypes() {
        return List.of();
    }

    /** Versioned connector operations available for agent-tool binding; not connection-specific grants. */
    default List<ToolOperationDescriptor> toolOperations() {
        return List.of();
    }

    default Map<String, Poller> pollers() {
        return Map.of();
    }

    default Map<String, WebhookProvider> webhookProviders() {
        return Map.of();
    }

    default List<DomainHandler> handlers() {
        return List.of();
    }

    /**
     * Metadata catalog contributed by this extension. Descriptors do not replace
     * executable handlers; they describe selectable components for authoring and
     * release-time dependency resolution.
     */
    default List<ComponentDescriptor> components() {
        return List.of();
    }

    /**
     * Executable bindings for components contributed by this extension.
     * Each binding must match a descriptor returned by {@link #components()}.
     * The runtime validates exact version and executor family before activation.
     */
    default List<ComponentExecutorCatalog.ComponentExecutorBinding> componentExecutors() {
        return List.of();
    }

    /**
     * Optional deployment capabilities for the exact component versions contributed
     * by this extension. Existing extensions remain source-compatible and default to
     * embedded-only behavior until they explicitly declare capabilities.
     */
    default List<ComponentExecutionCapabilities> executionCapabilities() {
        return List.of();
    }
}
