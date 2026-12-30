package tech.kayys.wayang.integration.camel;

import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;
import tech.kayys.wayang.eip.EipLoader;
import tech.kayys.wayang.eip.IdempotencyStore;
import tech.kayys.wayang.eip.Message;
import tech.kayys.wayang.expression.Scope;
import tech.kayys.wayang.integration.ir.ConditionExpression;
import tech.kayys.wayang.integration.ir.ConditionExpressionKind;
import tech.kayys.wayang.integration.ir.EndpointDefinition;
import tech.kayys.wayang.integration.ir.EndpointRole;
import tech.kayys.wayang.integration.ir.ErrorPolicy;
import tech.kayys.wayang.integration.ir.IntegrationDefinition;
import tech.kayys.wayang.integration.ir.RetryPolicy;
import tech.kayys.wayang.integration.ir.RouteDefinition;
import tech.kayys.wayang.integration.ir.RouteEdge;
import tech.kayys.wayang.integration.ir.RouteNode;
import tech.kayys.wayang.integration.spi.runtime.RuntimeConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Cross-engine contract test for the intentionally overlapping CBR behavior.
 * The legacy executor expresses the same header equality through its expression
 * language; the Camel adapter uses the typed schema-v3 HEADER_EQUALS condition.
 */
class LegacyCamelRoutingConformanceTest {

    private record RoutingCase(String name, Map<String, Object> headers, String expectedRoute) {
    }

    @Test
    void legacyRouterAndCamelCbrSelectTheSameBranchForSharedCases() throws Exception {
        List<RoutingCase> cases = List.of(
                new RoutingCase("matching string",
                        Map.of("tier", "gold", "correlationId", "corr-1"), "priority"),
                new RoutingCase("non-matching string",
                        Map.of("tier", "silver", "correlationId", "corr-2"), "fallback"),
                new RoutingCase("non-string value",
                        Map.of("tier", 7, "correlationId", "corr-3"), "fallback"),
                new RoutingCase("missing header",
                        Map.of("correlationId", "corr-4"), "fallback"));

        var legacy = EipLoader.load(
                Map.of("steps", List.of(Map.of(
                        "type", "router",
                        "routes", List.of(Map.of(
                                "when", "headers.tier == 'gold'",
                                "to", "priority")),
                        "otherwise", "fallback"))),
                new IdempotencyStore.InMemory(32));

        List<String> expectedPriorityBodies = new ArrayList<>();
        List<String> expectedFallbackBodies = new ArrayList<>();
        List<RoutingCase> expectedPriorityCases = new ArrayList<>();
        List<RoutingCase> expectedFallbackCases = new ArrayList<>();
        for (RoutingCase testCase : cases) {
            Message message = Message.of(testCase.name());
            for (Map.Entry<String, Object> header : testCase.headers().entrySet()) {
                message = message.withHeader(header.getKey(), header.getValue());
            }
            Message legacyOutput = legacy.run(message, Scope.empty()).getFirst();
            assertEquals(testCase.expectedRoute(), legacyOutput.headers().get("routeTo"),
                    "legacy route for fixture: " + testCase.name());
            assertEquals(testCase.name(), legacyOutput.body(),
                    "legacy router must preserve the message body");
            testCase.headers().forEach((name, value) -> assertEquals(value, legacyOutput.headers().get(name),
                    "legacy router must preserve header '" + name + "' for " + testCase.name()));

            if ("priority".equals(testCase.expectedRoute())) {
                expectedPriorityBodies.add(testCase.name());
                expectedPriorityCases.add(testCase);
            } else {
                expectedFallbackBodies.add(testCase.name());
                expectedFallbackCases.add(testCase);
            }
        }

        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            IntegrationDefinition definition = cbrDefinition();
            var receipt = runtime.deploy(new tech.kayys.wayang.integration.spi.runtime.IntegrationArtifact(
                    definition.integrationId(), "tenant-conformance", definition.version(),
                    definition.schemaVersion(),
                    tech.kayys.wayang.integration.ir.CanonicalIntegrationJson.sha256(
                            tech.kayys.wayang.integration.ir.CanonicalIntegrationJson.serialize(definition)),
                    tech.kayys.wayang.integration.ir.CanonicalIntegrationJson.serialize(definition)))
                    .toCompletableFuture().join();

            String sourceUri = CamelRouteCompiler.endpointUri(
                    "tenant-conformance", "routing-conformance", receipt.deploymentId(), "in");
            String priorityUri = CamelRouteCompiler.endpointUri(
                    "tenant-conformance", "routing-conformance", receipt.deploymentId(), "priority-out");
            String fallbackUri = CamelRouteCompiler.endpointUri(
                    "tenant-conformance", "routing-conformance", receipt.deploymentId(), "fallback-out");

            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(priorityUri).routeId("conformance-priority-" + receipt.deploymentId())
                            .to("mock:conformance-priority");
                    from(fallbackUri).routeId("conformance-fallback-" + receipt.deploymentId())
                            .to("mock:conformance-fallback");
                }
            });

            MockEndpoint priority = runtime.camelContext()
                    .getEndpoint("mock:conformance-priority", MockEndpoint.class);
            MockEndpoint fallback = runtime.camelContext()
                    .getEndpoint("mock:conformance-fallback", MockEndpoint.class);
            priority.expectedBodiesReceived(expectedPriorityBodies);
            fallback.expectedBodiesReceived(expectedFallbackBodies);

            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                for (RoutingCase testCase : cases) {
                    producer.sendBodyAndHeaders(sourceUri, testCase.name(), testCase.headers());
                }
                priority.assertIsSatisfied();
                fallback.assertIsSatisfied();
                assertPreservedHeaders(priority, expectedPriorityCases);
                assertPreservedHeaders(fallback, expectedFallbackCases);
            } finally {
                producer.stop();
            }

            runtime.undeploy(receipt.deploymentId()).toCompletableFuture().join();
        }
    }

    private static void assertPreservedHeaders(MockEndpoint endpoint, List<RoutingCase> expectedCases) {
        List<Exchange> exchanges = endpoint.getExchanges();
        assertEquals(expectedCases.size(), exchanges.size(), "unexpected exchange count");
        for (int index = 0; index < expectedCases.size(); index++) {
            RoutingCase expected = expectedCases.get(index);
            Exchange actual = exchanges.get(index);
            assertEquals(expected.name(), actual.getMessage().getBody(),
                    "Camel route must preserve the message body");
            expected.headers().forEach((name, value) -> assertEquals(value,
                    actual.getMessage().getHeader(name),
                    "Camel route must preserve header '" + name + "' for " + expected.name()));
            assertEquals(expected.headers().get("tier"), actual.getMessage().getHeader("tier"),
                    "Camel route must not introduce a missing routing header");
        }
    }

    private static IntegrationDefinition cbrDefinition() {
        ErrorPolicy policy = new ErrorPolicy(
                new RetryPolicy(1, 0, 0, 1.0d, false), null, true);
        return new IntegrationDefinition(3, "routing-conformance", "3.0.0",
                List.of(
                        new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("priority-out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of()),
                        new EndpointDefinition("fallback-out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("routing-conformance-route", "in", "router",
                        List.of(
                                new RouteNode("router", CamelRouteCompiler.CBR_PATTERN, Map.of(), null),
                                new RouteNode("priority-send", "wayang.send", Map.of(), "priority-out"),
                                new RouteNode("fallback-send", "wayang.send", Map.of(), "fallback-out")),
                        List.of(
                                new RouteEdge("router", "priority-send", null, "priority-condition", false),
                                new RouteEdge("router", "fallback-send", null, null, true)),
                        policy)),
                List.of(new ConditionExpression("priority-condition",
                        ConditionExpressionKind.HEADER_EQUALS, "tier", "gold")));
    }
}
