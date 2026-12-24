package tech.kayys.wayang.integration.camel;

import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;
import tech.kayys.wayang.integration.ir.EndpointDefinition;
import tech.kayys.wayang.integration.ir.EndpointRole;
import tech.kayys.wayang.integration.ir.ErrorPolicy;
import tech.kayys.wayang.integration.ir.IntegrationDefinition;
import tech.kayys.wayang.integration.ir.RetryPolicy;
import tech.kayys.wayang.integration.ir.RouteDefinition;
import tech.kayys.wayang.integration.ir.RouteNode;
import tech.kayys.wayang.integration.ir.CanonicalIntegrationJson;
import tech.kayys.wayang.integration.spi.runtime.DeploymentStatus;
import tech.kayys.wayang.integration.spi.runtime.IntegrationArtifact;
import tech.kayys.wayang.integration.spi.runtime.RuntimeConfiguration;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CamelCoreIntegrationRuntimeTest {
    @Test
    void deploysDirectRouteAndUndeploysIt() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            IntegrationDefinition definition = definition();
            IntegrationArtifact artifact = artifact(definition);
            var receipt = runtime.deploy(artifact).toCompletableFuture().join();

            assertEquals(DeploymentStatus.ACTIVE, runtime.status(receipt.deploymentId()).orElseThrow());
            String sourceUri = CamelRouteCompiler.endpointUri("tenant-a", "orders", receipt.deploymentId(), "in");
            String targetUri = CamelRouteCompiler.endpointUri("tenant-a", "orders", receipt.deploymentId(), "out");

            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(targetUri).routeId("test-target-" + receipt.deploymentId()).to("mock:wayang-target");
                }
            });
            MockEndpoint target = runtime.camelContext().getEndpoint("mock:wayang-target", MockEndpoint.class);
            target.expectedBodiesReceived("payload");

            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBody(sourceUri, "payload");
                target.assertIsSatisfied();
            } finally {
                producer.stop();
            }

            runtime.undeploy(receipt.deploymentId()).toCompletableFuture().join();
            assertEquals(DeploymentStatus.STOPPED, runtime.status(receipt.deploymentId()).orElseThrow());
        }
    }

    @Test
    void rejectsValidJsonThatIsNotCanonicalBeforeCreatingDeployment() {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            String canonical = CanonicalIntegrationJson.serialize(definition());
            String nonCanonical = canonical.replace(
                    "{\\"schemaVersion\\":1,\\"integrationId\\":\\"orders\\"",
                    "{\\"integrationId\\":\\"orders\\",\\"schemaVersion\\":1");
            assertTrue(!canonical.equals(nonCanonical));
            IntegrationArtifact artifact = new IntegrationArtifact("orders", "tenant-a", "1.0.0", 1,
                    CanonicalIntegrationJson.sha256(nonCanonical), nonCanonical);

            assertThrows(java.util.concurrent.CompletionException.class,
                    () -> runtime.deploy(artifact).toCompletableFuture().join());
            assertTrue(runtime.camelContext().getRoutes().isEmpty());
        }
    }

    @Test
    void rejectsUnsupportedPatternBeforeCreatingDeployment() {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            IntegrationDefinition valid = definition();
            RouteDefinition route = valid.routes().getFirst();
            RouteNode unsupported = new RouteNode("send-1", "camel.raw", Map.of(), "out");
            IntegrationDefinition invalid = new IntegrationDefinition(1, "orders", "1.0.0",
                    valid.endpoints(), List.of(new RouteDefinition(route.routeId(), route.sourceEndpointId(),
                    route.startNodeId(), List.of(unsupported), List.of(), route.errorPolicy())));
            assertThrows(java.util.concurrent.CompletionException.class,
                    () -> runtime.deploy(artifact(invalid)).toCompletableFuture().join());
            assertTrue(runtime.camelContext().getRoutes().isEmpty());
        }
    }

    private static IntegrationDefinition definition() {
        ErrorPolicy errorPolicy = new ErrorPolicy(new RetryPolicy(1, 0, 0, 1.0d, false), null, true);
        return new IntegrationDefinition(1, "orders", "1.0.0",
                List.of(
                        new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("orders-route", "in", "send-1",
                        List.of(new RouteNode("send-1", "wayang.send", Map.of(), "out")),
                        List.of(), errorPolicy)));
    }

    private static IntegrationArtifact artifact(IntegrationDefinition definition) {
        String canonical = CanonicalIntegrationJson.serialize(definition);
        return new IntegrationArtifact(definition.integrationId(), "tenant-a", definition.version(),
                definition.schemaVersion(), CanonicalIntegrationJson.sha256(canonical), canonical);
    }
}