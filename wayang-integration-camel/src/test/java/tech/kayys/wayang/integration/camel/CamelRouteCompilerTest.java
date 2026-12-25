package tech.kayys.wayang.integration.camel;

import org.junit.jupiter.api.Test;
import tech.kayys.wayang.integration.ir.EndpointDefinition;
import tech.kayys.wayang.integration.ir.EndpointRole;
import tech.kayys.wayang.integration.ir.ErrorPolicy;
import tech.kayys.wayang.integration.ir.IntegrationDefinition;
import tech.kayys.wayang.integration.ir.RetryPolicy;
import tech.kayys.wayang.integration.ir.RouteDefinition;
import tech.kayys.wayang.integration.ir.RouteEdge;
import tech.kayys.wayang.integration.ir.RouteNode;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CamelRouteCompilerTest {
    @Test
    void compilesAConnectedLinearSendPath() {
        ErrorPolicy policy = defaultPolicy();
        IntegrationDefinition definition = new IntegrationDefinition(1, "billing", "1",
                List.of(
                        new EndpointDefinition("source", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("first", "direct", EndpointRole.PRODUCER, Map.of(), Map.of()),
                        new EndpointDefinition("second", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("billing-route", "source", "a",
                        List.of(new RouteNode("a", "wayang.send", Map.of(), "first"),
                                new RouteNode("b", "wayang.send", Map.of(), "second")),
                        List.of(new RouteEdge("a", "b", null)), policy)));

        var compiled = new CamelRouteCompiler().compile(definition, "tenant", "deployment");
        assertEquals(1, compiled.size());
        assertEquals(2, compiled.getFirst().targetUris().size());
        assertEquals(compiled.getFirst().sourceUri(),
                CamelRouteCompiler.endpointUri("tenant", "billing", "deployment", "source"));
    }

    @Test
    void generatedEndpointUrisAreOpaqueAndScopedToDeploymentIdentity() {
        String baseline = CamelRouteCompiler.endpointUri("tenant-a", "billing", "deployment-a", "source");

        assertEquals(baseline,
                CamelRouteCompiler.endpointUri("tenant-a", "billing", "deployment-a", "source"));
        assertNotEquals(baseline,
                CamelRouteCompiler.endpointUri("tenant-b", "billing", "deployment-a", "source"));
        assertNotEquals(baseline,
                CamelRouteCompiler.endpointUri("tenant-a", "other-integration", "deployment-a", "source"));
        assertNotEquals(baseline,
                CamelRouteCompiler.endpointUri("tenant-a", "billing", "deployment-b", "source"));
        assertNotEquals(baseline,
                CamelRouteCompiler.endpointUri("tenant-a", "billing", "deployment-a", "other-endpoint"));
        assertTrue(baseline.matches("direct:wayang-[0-9a-f]{32}"));
        assertFalse(baseline.contains("tenant-a"));
        assertFalse(baseline.contains("billing"));
        assertFalse(baseline.contains("source"));
    }

    @Test
    void rejectsConditionalEdgesAndNonDefaultDeliveryPolicies() {
        IntegrationDefinition base = new IntegrationDefinition(1, "billing", "1",
                List.of(new EndpointDefinition("source", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("target", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("route", "source", "a",
                        List.of(new RouteNode("a", "wayang.send", Map.of(), "target")), List.of(),
                        new ErrorPolicy(new RetryPolicy(2, 10, 100, 2.0d, true), null, true))));
        assertThrows(IllegalArgumentException.class,
                () -> new CamelRouteCompiler().compile(base, "tenant", "deployment"));
    }

    @Test
    void rejectsTwoRoutesClaimingTheSameDirectConsumerEndpoint() {
        ErrorPolicy policy = defaultPolicy();
        IntegrationDefinition definition = new IntegrationDefinition(1, "billing", "1",
                List.of(
                        new EndpointDefinition("source", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("target-a", "direct", EndpointRole.PRODUCER, Map.of(), Map.of()),
                        new EndpointDefinition("target-b", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(
                        new RouteDefinition("route-a", "source", "a",
                                List.of(new RouteNode("a", "wayang.send", Map.of(), "target-a")), List.of(), policy),
                        new RouteDefinition("route-b", "source", "b",
                                List.of(new RouteNode("b", "wayang.send", Map.of(), "target-b")), List.of(), policy)));

        assertThrows(IllegalArgumentException.class,
                () -> new CamelRouteCompiler().compile(definition, "tenant", "deployment"));
    }

    @Test
    void rejectsCrossRouteDirectEndpointCycles() {
        ErrorPolicy policy = defaultPolicy();
        IntegrationDefinition definition = new IntegrationDefinition(1, "billing", "1",
                List.of(
                        new EndpointDefinition("endpoint-a", "direct", EndpointRole.BIDIRECTIONAL, Map.of(), Map.of()),
                        new EndpointDefinition("endpoint-b", "direct", EndpointRole.BIDIRECTIONAL, Map.of(), Map.of())),
                List.of(
                        new RouteDefinition("route-a-to-b", "endpoint-a", "send-a",
                                List.of(new RouteNode("send-a", "wayang.send", Map.of(), "endpoint-b")),
                                List.of(), policy),
                        new RouteDefinition("route-b-to-a", "endpoint-b", "send-b",
                                List.of(new RouteNode("send-b", "wayang.send", Map.of(), "endpoint-a")),
                                List.of(), policy)));

        assertThrows(IllegalArgumentException.class,
                () -> new CamelRouteCompiler().compile(definition, "tenant", "deployment"));
    }

    private static ErrorPolicy defaultPolicy() {
        return new ErrorPolicy(new RetryPolicy(1, 0, 0, 1.0d, false), null, true);
    }
}