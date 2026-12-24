package tech.kayys.wayang.integration.spi.runtime;

/** Creates a runtime implementation from non-secret configuration. */
public interface IntegrationRuntimeProvider {
    String providerId();
    IntegrationRuntime create(RuntimeConfiguration configuration);
}
