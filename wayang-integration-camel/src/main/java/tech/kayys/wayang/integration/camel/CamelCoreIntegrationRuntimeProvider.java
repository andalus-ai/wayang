package tech.kayys.wayang.integration.camel;

import tech.kayys.wayang.integration.spi.runtime.IntegrationRuntime;
import tech.kayys.wayang.integration.spi.runtime.IntegrationRuntimeProvider;
import tech.kayys.wayang.integration.spi.runtime.RuntimeConfiguration;

/** ServiceLoader entry point for the Apache Camel Core integration runtime. */
public final class CamelCoreIntegrationRuntimeProvider implements IntegrationRuntimeProvider {
    public static final String PROVIDER_ID = "apache-camel-core";

    @Override
    public String providerId() {
        return PROVIDER_ID;
    }

    @Override
    public IntegrationRuntime create(RuntimeConfiguration configuration) {
        return new CamelCoreIntegrationRuntime(configuration);
    }
}