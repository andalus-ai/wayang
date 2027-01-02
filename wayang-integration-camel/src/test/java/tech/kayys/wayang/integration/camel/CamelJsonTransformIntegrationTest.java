package tech.kayys.wayang.integration.camel;

import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;
import tech.kayys.wayang.integration.ir.CanonicalIntegrationJson;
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

import static org.junit.jupiter.api.Assertions.assertThrows;

class CamelJsonTransformIntegrationTest {
    @Test
    void setsRenamesAndRemovesNestedObjectProperties() throws Exception {
        IntegrationDefinition definition = new IntegrationDefinition(3, "json-mapping", "1",
                List.of(
                        new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("mapping", "in", "set-active",
                        List.of(
                                new RouteNode("set-active", "wayang.json-transform",
                                        Map.of("operation", "set", "path", "profile.active", "value", "false"), null),
                                new RouteNode("rename-name", "wayang.json-transform",
                                        Map.of("operation", "rename", "path", "profile.name", "to", "profile.fullName"), null),
                                new RouteNode("remove-active", "wayang.json-transform",
                                        Map.of("operation", "remove", "path", "profile.active"), null),
                                new RouteNode("send", "wayang.send", Map.of(), "out")),
                        List.of(new RouteEdge("set-active", "rename-name", null),
                                new RouteEdge("rename-name", "remove-active", null),
                                new RouteEdge("remove-active", "send", null)), defaultPolicy())),
                List.of());

        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var receipt = runtime.deploy(artifact(definition)).toCompletableFuture().join();
            String sourceUri = CamelRouteCompiler.endpointUri(
                    "tenant-a", "json-mapping", receipt.deploymentId(), "in");
            String targetUri = CamelRouteCompiler.endpointUri(
                    "tenant-a", "json-mapping", receipt.deploymentId(), "out");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(targetUri).routeId("json-mapping-target-" + receipt.deploymentId())
                            .to("mock:json-mapping-result");
                }
            });
            MockEndpoint result = runtime.camelContext()
                    .getEndpoint("mock:json-mapping-result", MockEndpoint.class);
            result.expectedMessageCount(1);
            result.expectedBodiesReceived("{\"profile\":{\"fullName\":\"Ada\"}}");
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBody(sourceUri, "{\"profile\":{\"name\":\"Ada\",\"active\":true}}");
                result.assertIsSatisfied();
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void rejectsScriptsArraysAndInvalidJsonLiteralsAtCompileTime() {
        assertThrows(IllegalArgumentException.class, () -> compileNode(
                Map.of("operation", "script", "path", "profile.name", "value", "return 1")));
        assertThrows(IllegalArgumentException.class, () -> compileNode(
                Map.of("operation", "remove", "path", "profile.items[0]")));
        assertThrows(IllegalArgumentException.class, () -> compileNode(
                Map.of("operation", "set", "path", "profile.name", "value", "{\"x\":1,\"x\":2}")));
        assertThrows(IllegalArgumentException.class, () -> compileNode(
                Map.of("operation", "set", "path", "profile.name", "value", "\"ok\" trailing")));
    }

    private static void compileNode(Map<String, String> properties) {
        IntegrationDefinition definition = new IntegrationDefinition(3, "invalid-json-map", "1",
                List.of(
                        new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("route", "in", "mapping",
                        List.of(new RouteNode("mapping", "wayang.json-transform", properties, null),
                                new RouteNode("send", "wayang.send", Map.of(), "out")),
                        List.of(new RouteEdge("mapping", "send", null)), defaultPolicy())),
                List.of());
        new CamelRouteCompiler().compile(definition, "tenant-a", "deployment-a");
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
