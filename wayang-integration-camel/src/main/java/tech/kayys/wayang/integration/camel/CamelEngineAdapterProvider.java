package tech.kayys.wayang.integration.camel;

import java.util.List;

import tech.kayys.wayang.api.definition.EngineAdapterDescriptor;
import tech.kayys.wayang.api.definition.EngineAdapterProvider;

/** Publishes the Camel adapter as a trusted Studio-selectable engine adapter. */
public final class CamelEngineAdapterProvider implements EngineAdapterProvider {
    public static final String ADAPTER_ID = "apache-camel-core";
    public static final String PROVIDER_ID = "wayang.integration.camel";

    @Override
    public String id() {
        return PROVIDER_ID;
    }

    @Override
    public String version() {
        return "1.0.0";
    }

    @Override
    public List<EngineAdapterDescriptor> adapters() {
        return List.of(new EngineAdapterDescriptor(
                ADAPTER_ID,
                "1.0.0",
                id(),
                "wayang.integration",
                List.of("wayang.eip.pipeline"),
                List.of(ADAPTER_ID)));
    }
}
