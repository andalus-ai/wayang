package tech.kayys.wayang.runtime;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.definition.DefinitionRequirementExtractorRegistry;

class DefinitionRequirementExtractorDiscoveryTest {
    @Test
    void runtimeClasspathDiscoversEveryBundledDomainDefinitionProvider() {
        var registry = DefinitionRequirementExtractorRegistry.load();
        for (String apiVersion : new String[] {
                "wayang.process/v1",
                "wayang.decision/v1",
                "wayang.agent/v1",
                "wayang.integration.pipeline/v1",
                "wayang.skill/v1" }) {
            assertDoesNotThrow(() -> registry.require(apiVersion), apiVersion);
        }
    }

    @Test
    void registryDoesNotInventProvidersForOptionalDefinitionFamilies() {
        var registry = DefinitionRequirementExtractorRegistry.load();
        assertThrows(IllegalArgumentException.class, () -> registry.require("acme.custom/v1"));
    }
}
