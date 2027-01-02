package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Map;

import org.junit.jupiter.api.Test;

class AgentToolConnectorTypeMappingsTest {

    @Test
    void derivesAnExactReverseMapping() {
        AgentToolConnectorTypeMappings mappings = new AgentToolConnectorTypeMappings(
                Map.of("gmail", "google.gmail", "github", "github.api"));

        assertEquals(Map.of("gmail", "google.gmail", "github", "github.api"), mappings.connectorIdsByType());
        assertEquals(Map.of("google.gmail", "gmail", "github.api", "github"), mappings.connectorTypesById());
    }

    @Test
    void rejectsDuplicateConnectorIds() {
        assertThrows(IllegalArgumentException.class, () -> new AgentToolConnectorTypeMappings(
                Map.of("gmail", "google.api", "gcal", "google.api")));
    }

    @Test
    void rejectsInconsistentCanonicalReverseMapping() {
        assertThrows(IllegalArgumentException.class, () -> new AgentToolConnectorTypeMappings(
                Map.of("gmail", "google.gmail"),
                Map.of("google.gmail", "gcal")));
    }
}
