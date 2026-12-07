package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.WayangApi;
import tech.kayys.wayang.api.definition.DefinitionTypeRegistry;

class DefinitionTypeCatalogResourceTest {

    @Test
    void exposesTrustedBuiltInDefinitionTypesAndCanonicalPipelineId() {
        var resource = new DefinitionTypeCatalogResource();
        resource.api = new WayangApi(null, null, null, null, null, Clock.systemUTC(),
                DefinitionTypeRegistry.builtins());

        var types = resource.list();

        assertEquals(5, types.size());
        var pipeline = types.stream()
                .filter(type -> "Pipeline".equals(type.kind()))
                .findFirst()
                .orElseThrow();
        assertEquals("wayang.integration.pipeline/v1", pipeline.apiVersion());
        assertEquals("PIPELINE", pipeline.legacyKind().name());
        assertEquals(java.util.List.of("wayang.integration"), pipeline.studioEngineIds());
        assertTrue(pipeline.engineIds().isEmpty(),
                "Studio engine ownership is not an installed runtime adapter");
    }

    @Test
    void catalogContainsNoClientRegisteredOrLegacyDuplicateTypes() {
        var resource = new DefinitionTypeCatalogResource();
        resource.api = new WayangApi(null, null, null, null, null, Clock.systemUTC(),
                DefinitionTypeRegistry.builtins());

        var types = resource.list();

        assertTrue(types.stream().anyMatch(type -> "wayang.process/v1".equals(type.apiVersion())));
        assertTrue(types.stream().anyMatch(type -> "wayang.decision/v1".equals(type.apiVersion())));
        assertTrue(types.stream().anyMatch(type -> "wayang.agent/v1".equals(type.apiVersion())));
        assertTrue(types.stream().anyMatch(type -> "wayang.skill/v1".equals(type.apiVersion())));
        assertEquals(java.util.List.of("wayang.bpmn"),
                types.stream().filter(type -> "wayang.process/v1".equals(type.apiVersion()))
                        .findFirst().orElseThrow().studioEngineIds());
        assertEquals(java.util.List.of("wayang.dmn"),
                types.stream().filter(type -> "wayang.decision/v1".equals(type.apiVersion()))
                        .findFirst().orElseThrow().studioEngineIds());
        assertEquals(java.util.List.of("andalus.agent"),
                types.stream().filter(type -> "wayang.agent/v1".equals(type.apiVersion()))
                        .findFirst().orElseThrow().studioEngineIds());
        assertTrue(types.stream().filter(type -> "wayang.skill/v1".equals(type.apiVersion()))
                .findFirst().orElseThrow().studioEngineIds().isEmpty());
        assertFalse(types.stream().anyMatch(type -> "wayang.pipeline/v1".equals(type.apiVersion())));
    }
}
