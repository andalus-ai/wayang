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


    @Test
    void selectsFirstDeclaredMatchingBranchAndUsesDefaultForNonMatch() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            IntegrationDefinition definition = overlappingCbrDefinition();
            String canonical = tech.kayys.wayang.integration.ir.CanonicalIntegrationJson.serialize(definition);
            var receipt = runtime.deploy(new tech.kayys.wayang.integration.spi.runtime.IntegrationArtifact(
                    definition.integrationId(), "tenant-cbr-order", definition.version(),
                    definition.schemaVersion(),
                    tech.kayys.wayang.integration.ir.CanonicalIntegrationJson.sha256(canonical), canonical))
                    .toCompletableFuture().join();

            String sourceUri = CamelRouteCompiler.endpointUri(
                    "tenant-cbr-order", "cbr-order", receipt.deploymentId(), "in");
            String firstUri = CamelRouteCompiler.endpointUri(
                    "tenant-cbr-order", "cbr-order", receipt.deploymentId(), "first-out");
            String secondUri = CamelRouteCompiler.endpointUri(
                    "tenant-cbr-order", "cbr-order", receipt.deploymentId(), "second-out");
            String fallbackUri = CamelRouteCompiler.endpointUri(
                    "tenant-cbr-order", "cbr-order", receipt.deploymentId(), "fallback-out");

            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(firstUri).routeId("cbr-first-" + receipt.deploymentId()).to("mock:cbr-first");
                    from(secondUri).routeId("cbr-second-" + receipt.deploymentId()).to("mock:cbr-second");
                    from(fallbackUri).routeId("cbr-fallback-" + receipt.deploymentId()).to("mock:cbr-fallback");
                }
            });

            MockEndpoint first = runtime.camelContext().getEndpoint("mock:cbr-first", MockEndpoint.class);
            MockEndpoint second = runtime.camelContext().getEndpoint("mock:cbr-second", MockEndpoint.class);
            MockEndpoint fallback = runtime.camelContext().getEndpoint("mock:cbr-fallback", MockEndpoint.class);
            first.expectedBodiesReceived("first-declared");
            second.expectedMessageCount(0);
            fallback.expectedBodiesReceived("default-selected");

            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                // Both predicates match. The declared edge order, not expression ID order,
                // determines the selected branch. Header-name matching is case-insensitive.
                producer.sendBodyAndHeaders(sourceUri, "first-declared",
                        Map.of("X-ORDER-TIER", "gold"));
                producer.sendBodyAndHeaders(sourceUri, "default-selected",
                        Map.of("X-ORDER-TIER", "silver"));
                first.assertIsSatisfied();
                second.assertIsSatisfied();
                fallback.assertIsSatisfied();
            } finally {
                producer.stop();
            }

            runtime.undeploy(receipt.deploymentId()).toCompletableFuture().join();
        }
    }

    private static IntegrationDefinition overlappingCbrDefinition() {
        ErrorPolicy policy = new ErrorPolicy(
                new RetryPolicy(1, 0, 0, 1.0d, false), null, true);
        return new IntegrationDefinition(3, "cbr-order", "3.0.0",
                List.of(
                        new tech.kayys.wayang.integration.ir.EndpointDefinition(
                                "in", "direct", tech.kayys.wayang.integration.ir.EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new tech.kayys.wayang.integration.ir.EndpointDefinition(
                                "first-out", "direct", tech.kayys.wayang.integration.ir.EndpointRole.PRODUCER, Map.of(), Map.of()),
                        new tech.kayys.wayang.integration.ir.EndpointDefinition(
                                "second-out", "direct", tech.kayys.wayang.integration.ir.EndpointRole.PRODUCER, Map.of(), Map.of()),
                        new tech.kayys.wayang.integration.ir.EndpointDefinition(
                                "fallback-out", "direct", tech.kayys.wayang.integration.ir.EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("cbr-order-route", "in", "router",
                        List.of(
                                new tech.kayys.wayang.integration.ir.RouteNode(
                                        "router", CamelRouteCompiler.CBR_PATTERN, Map.of(), null),
                                new tech.kayys.wayang.integration.ir.RouteNode(
                                        "first-send", "wayang.send", Map.of(), "first-out"),
                                new tech.kayys.wayang.integration.ir.RouteNode(
                                        "second-send", "wayang.send", Map.of(), "second-out"),
                                new tech.kayys.wayang.integration.ir.RouteNode(
                                        "fallback-send", "wayang.send", Map.of(), "fallback-out")),
                        List.of(
                                new tech.kayys.wayang.integration.ir.RouteEdge(
                                        "router", "first-send", null, "first-gold", false),
                                new tech.kayys.wayang.integration.ir.RouteEdge(
                                        "router", "second-send", null, "second-gold", false),
                                new tech.kayys.wayang.integration.ir.RouteEdge(
                                        "router", "fallback-send", null, null, true)),
                        policy)),
                List.of(
                        new tech.kayys.wayang.integration.ir.ConditionExpression(
                                "first-gold",
                                tech.kayys.wayang.integration.ir.ConditionExpressionKind.HEADER_EQUALS,
                                "x-order-tier", "gold"),
                        new tech.kayys.wayang.integration.ir.ConditionExpression(
                                "second-gold",
                                tech.kayys.wayang.integration.ir.ConditionExpressionKind.HEADER_EQUALS,
                                "x-order-tier", "gold")));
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
