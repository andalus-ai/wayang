package tech.kayys.wayang.rest.integration;

import java.util.Map;

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.integration.spi.runtime.IntegrationRuntime;
import tech.kayys.wayang.integration.spi.runtime.IntegrationRuntimeProviderRegistry;
import tech.kayys.wayang.integration.spi.runtime.RuntimeConfiguration;

/**
 * Owns the process-local integration runtime selected from the engine-neutral provider SPI.
 * The provider implementation is a deployment-time dependency; REST code never imports engine types.
 */
@ApplicationScoped
public class IntegrationRuntimeRegistry {

    @ConfigProperty(name = "wayang.integration.runtime.provider", defaultValue = "apache-camel-core")
    String providerId;

    @ConfigProperty(name = "wayang.integration.runtime.id", defaultValue = "wayang-api")
    String runtimeId;

    private volatile IntegrationRuntime runtime;
    private volatile IntegrationRuntimeProviderRegistry providers;

    public IntegrationRuntime runtime() {
        IntegrationRuntime current = runtime;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            current = runtime;
            if (current == null) {
                current = createRuntime();
                runtime = current;
            }
        }
        return current;
    }

    private IntegrationRuntime createRuntime() {
        try {
            return providerRegistry().create(providerId,
                    new RuntimeConfiguration(Map.of("runtime.id", runtimeId)));
        } catch (RuntimeException | java.util.ServiceConfigurationError failure) {
            throw new ApiException(ApiException.Code.UNAVAILABLE,
                    "Unable to initialize the configured integration runtime provider");
        }
    }

    private IntegrationRuntimeProviderRegistry providerRegistry() {
        IntegrationRuntimeProviderRegistry current = providers;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            current = providers;
            if (current == null) {
                current = IntegrationRuntimeProviderRegistry.discover();
                providers = current;
            }
        }
        return current;
    }

    @PreDestroy
    void shutdown() {
        IntegrationRuntime current = runtime;
        if (current != null) {
            current.close();
            runtime = null;
        }
    }
}
