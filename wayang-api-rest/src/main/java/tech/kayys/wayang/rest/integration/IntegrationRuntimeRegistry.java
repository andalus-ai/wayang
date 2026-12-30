package tech.kayys.wayang.rest.integration;

import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.integration.spi.runtime.IntegrationRuntime;
import tech.kayys.wayang.integration.spi.runtime.IntegrationRuntimeProvider;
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
            List<IntegrationRuntimeProvider> matches = ServiceLoader.load(IntegrationRuntimeProvider.class)
                    .stream()
                    .map(ServiceLoader.Provider::get)
                    .filter(provider -> providerId.equals(provider.providerId()))
                    .toList();
            if (matches.size() != 1) {
                throw new ApiException(ApiException.Code.UNAVAILABLE,
                        matches.isEmpty()
                                ? "Configured integration runtime provider is not installed"
                                : "More than one integration runtime provider has the configured identifier");
            }
            IntegrationRuntime created = matches.get(0).create(new RuntimeConfiguration(Map.of("runtime.id", runtimeId)));
            if (created == null) {
                throw new ApiException(ApiException.Code.UNAVAILABLE, "Configured integration runtime provider returned no runtime");
            }
            return created;
        } catch (ApiException failure) {
            throw failure;
        } catch (RuntimeException | java.util.ServiceConfigurationError failure) {
            throw new ApiException(ApiException.Code.UNAVAILABLE, "Unable to initialize the integration runtime");
        }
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
