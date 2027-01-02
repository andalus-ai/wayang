package tech.kayys.wayang.integration.spi.runtime;

/**
 * Creates an engine-specific runtime from non-secret configuration.
 *
 * <p>Providers are installed and discovered through trusted application classpaths or
 * administrator-controlled extension registries. Implementations must not interpret
 * workflow-supplied class names, endpoint URIs, or artifact fields as provider selection.
 */
public interface IntegrationRuntimeProvider {
    /** Stable, lowercase identifier used by trusted deployment configuration. */
    String providerId();

    /** Creates one independently managed runtime instance. */
    IntegrationRuntime create(RuntimeConfiguration configuration);
}
