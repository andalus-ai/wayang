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
import tech.kayys.wayang.integration.ir.RouteNode;
import tech.kayys.wayang.integration.spi.runtime.IntegrationArtifact;
import tech.kayys.wayang.integration.spi.runtime.RuntimeConfiguration;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Runtime-level conformance tests for the supported basic Direct routing contract. */
class CamelBasicRoutingConformanceTest {

    @Test
    void composesDirectRoutesAndPreservesExchangeBodyAndHeaders() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            IntegrationDefinition definition = chainedDefinition();
            var receipt = runtime.deploy(artifact(definition)).toCompletableFuture().join();

            String source = CamelRouteCompiler.endpointUri(
                    "tenant-a", "basic-routing", receipt.deploymentId(), "in");
            String stage = CamelRouteCompiler.endpointUri(
                    "tenant-a", "basic-routing", receipt.deploymentId(), "stage-in");
            String target = CamelRouteCompiler.endpointUri(
                    "tenant-a", "basic-routing", receipt.deploymentId(), "out");

            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(target).routeId("basic-routing-observer-" + receipt.deploymentId())
                            .to("mock:basic-routing-result");
                }
            });

            MockEndpoint result = runtime.camelContext()
                    .getEndpoint("mock:basic-routing-result", MockEndpoint.class);
            result.expectedMessageCount(1);
            result.expectedBodiesReceived("order-1042");
            result.expectedHeaderReceived("x-correlation-id", "corr-1042");
            result.expectedHeaderReceived("x-tenant-context", "tenant-a");

            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBodyAndHeaders(source, "order-1042", Map.of(
                        "x-correlation-id", "corr-1042",
                        "x-tenant-context", "tenant-a"));
                result.assertIsSatisfied();
            } finally {
                producer.stop();
            }

            assertEquals(2, runtime.camelContext().getRoutes().stream()
                    .filter(route -> route.getId().startsWith("wayang-"))
                    .count());
            runtime.undeploy(receipt.deploymentId()).toCompletableFuture().join();
        }
    }

    private static IntegrationDefinition chainedDefinition() {
        ErrorPolicy policy = new ErrorPolicy(
                new RetryPolicy(1, 0, 0, 1.0d, false), null, true);
        return new IntegrationDefinition(1, "basic-routing", "1.0.0",
                List.of(
                        new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("stage-in", "direct", EndpointRole.BIDIRECTIONAL, Map.of(), Map.of()),
                        new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(
                        new RouteDefinition("ingress", "in", "send-to-stage",
                                List.of(new RouteNode("send-to-stage", "wayang.send", Map.of(), "stage-in")),
                                List.of(), policy),
                        new RouteDefinition("egress", "stage-in", "send-to-out",
                                List.of(new RouteNode("send-to-out", "wayang.send", Map.of(), "out")),
                                List.of(), policy)));
    }

    private static IntegrationArtifact artifact(IntegrationDefinition definition) {
        String canonical = CanonicalIntegrationJson.serialize(definition);
        return new IntegrationArtifact(definition.integrationId(), "tenant-a", definition.version(),
                definition.schemaVersion(), CanonicalIntegrationJson.sha256(canonical), canonical);
    }
}
