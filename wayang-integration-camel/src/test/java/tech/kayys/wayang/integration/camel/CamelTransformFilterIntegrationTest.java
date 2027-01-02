package tech.kayys.wayang.integration.camel;

import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;
import tech.kayys.wayang.integration.ir.CanonicalIntegrationJson;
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
import tech.kayys.wayang.integration.spi.runtime.IntegrationArtifact;
import tech.kayys.wayang.integration.spi.runtime.RuntimeConfiguration;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CamelTransformFilterIntegrationTest {
    @Test
    void transformsAcceptedMessagesAndStopsMessagesThatDoNotMatchFilter() throws Exception {
        IntegrationDefinition definition = new IntegrationDefinition(3, "message-processing", "1",
                List.of(
                        new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("processing", "in", "prefix",
                        List.of(
                                new RouteNode("trim", "wayang.transform",
                                        Map.of("operation", "trim"), null),
                                new RouteNode("lowercase", "wayang.transform",
                                        Map.of("operation", "lowercase"), null),
                                new RouteNode("prefix", "wayang.transform",
                                        Map.of("operation", "prefix", "value", "normalized:"), null),
                                new RouteNode("uppercase", "wayang.transform",
                                        Map.of("operation", "uppercase"), null),
                                new RouteNode("replace", "wayang.transform",
                                        Map.of("operation", "replace", "search", "HELLO", "replacement", "WORLD"), null),
                                new RouteNode("suffix", "wayang.transform",
                                        Map.of("operation", "suffix", "value", "!"), null),
                                new RouteNode("filter", "wayang.filter",
                                        Map.of("conditionExpressionId", "accepted"), null),
                                new RouteNode("send", "wayang.send", Map.of(), "out")),
                        List.of(new RouteEdge("trim", "lowercase", null),
                                new RouteEdge("lowercase", "prefix", null),
                                new RouteEdge("prefix", "uppercase", null),
                                new RouteEdge("uppercase", "replace", null),
                                new RouteEdge("replace", "suffix", null),
                                new RouteEdge("suffix", "filter", null),
                                new RouteEdge("filter", "send", null)),
                        defaultPolicy())),
                List.of(new ConditionExpression("accepted", ConditionExpressionKind.HEADER_EQUALS,
                        "X-Accepted", "true")));

        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var receipt = runtime.deploy(artifact(definition)).toCompletableFuture().join();
            String sourceUri = CamelRouteCompiler.endpointUri(
                    "tenant-a", "message-processing", receipt.deploymentId(), "in");
            String targetUri = CamelRouteCompiler.endpointUri(
                    "tenant-a", "message-processing", receipt.deploymentId(), "out");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(targetUri).routeId("transform-filter-target-" + receipt.deploymentId())
                            .to("mock:transform-filter-result");
                }
            });

            MockEndpoint result = runtime.camelContext()
                    .getEndpoint("mock:transform-filter-result", MockEndpoint.class);
            result.expectedMessageCount(1);
            result.expectedBodiesReceived("NORMALIZED:WORLD!");

            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBodyAndHeader(sourceUri, " HELLO ", "x-accepted", "true");
                producer.sendBodyAndHeader(sourceUri, "discard-me", "x-accepted", "false");
                result.assertIsSatisfied();
                assertEquals(1, result.getReceivedCounter());
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void rejectsUnsupportedTransformOperationsBeforeDeployment() {
        IntegrationDefinition definition = new IntegrationDefinition(1, "unsafe-transform", "1",
                List.of(new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("route", "in", "transform",
                        List.of(new RouteNode("transform", "wayang.transform",
                                Map.of("operation", "script", "value", "return 1"), null)),
                        List.of(), defaultPolicy())));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new CamelRouteCompiler().compile(definition, "tenant-a", "deployment-a"));

        IntegrationDefinition emptySearch = new IntegrationDefinition(1, "empty-search", "1",
                List.of(new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("route", "in", "transform",
                        List.of(new RouteNode("transform", "wayang.transform",
                                Map.of("operation", "replace", "search", "", "replacement", "x"), null),
                                new RouteNode("send", "wayang.send", Map.of(), "out")),
                        List.of(new RouteEdge("transform", "send", null)), defaultPolicy())),
                List.of());
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new CamelRouteCompiler().compile(emptySearch, "tenant-a", "deployment-a"));
    }

    private static ErrorPolicy defaultPolicy() {
        return new ErrorPolicy(new RetryPolicy(1, 0, 0, 1.0d, false), null, true);
    }

    private static IntegrationArtifact artifact(IntegrationDefinition definition) {
        String canonical = CanonicalIntegrationJson.serialize(definition);
        return new IntegrationArtifact(definition.integrationId(), "tenant-a", definition.version(),
                definition.schemaVersion(), CanonicalIntegrationJson.sha256(canonical), canonical);
    }
}
