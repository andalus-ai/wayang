package tech.kayys.wayang.integration.camel;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

class CamelEngineAdapterProviderTest {

    @Test
    void declaresTheCamelRuntimeProviderAndItsRequiredEipCapability() {
        var provider = new CamelEngineAdapterProvider();
        var descriptor = provider.adapters().getFirst();

        assertEquals("wayang.integration.camel", provider.id());
        assertEquals("apache-camel-core", descriptor.id());
        assertEquals("wayang.integration", descriptor.engineId());
        assertEquals(List.of("wayang.eip.pipeline"), descriptor.requiredRuntimeComponents());
        assertEquals(List.of("apache-camel-core"), descriptor.runtimeProviderIds());
    }
}
