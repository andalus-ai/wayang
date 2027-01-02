package tech.kayys.wayang.integration.camel;

import org.apache.camel.Exchange;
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
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CamelRoutingSlipDynamicRouterTest {
    private static final String TENANT = "tenant-routing";
    private static final ErrorPolicy POLICY =
            new ErrorPolicy(new RetryPolicy(1, 0, 0, 1.0d, false), null, true);

    @Test
    void routingSlipDispatchesSequentiallyAndPreservesExchangeState() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            IntegrationDefinition definition = routingSlipDefinition();
            var receipt = runtime.deploy(artifact(definition)).toCompletableFuture().join();
            String first = CamelRouteCompiler.endpointUri(TENANT, definition.integrationId(),
                    receipt.deploymentId(), "first");
            String second = CamelRouteCompiler.endpointUri(TENANT, definition.integrationId(),
                    receipt.deploymentId(), "second");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(first).process(exchange -> {
                        exchange.getMessage().setHeader("sequence", "first");
                        exchange.getMessage().setHeader("X-Correlation-Id", "corr-1");
                    });
                    from(second).process(exchange -> {
                        assertEquals("first", exchange.getMessage().getHeader("sequence"));
                        exchange.getMessage().setHeader("sequence", "second");
                    }).to("mock:routing-slip-complete");
                }
            });
            MockEndpoint complete = runtime.camelContext()
                    .getEndpoint("mock:routing-slip-complete", MockEndpoint.class);
            complete.expectedMessageCount(1);
            complete.expectedBodiesReceived("payload");
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                Exchange result = producer.send(CamelRouteCompiler.endpointUri(TENANT, definition.integrationId(),
                        receipt.deploymentId(), "in"),
                        exchange -> exchange.getMessage().setBody("payload"));
                assertTrue(!result.isFailed(), "routing slip should complete");
                complete.assertIsSatisfied();
                assertEquals("second", result.getMessage().getHeader("sequence"));
                assertEquals("corr-1", result.getMessage().getHeader("X-Correlation-Id"));
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void emptyRoutingSlipIsAValidNoOp() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            IntegrationDefinition definition = routingSlipDefinition("");
            var receipt = runtime.deploy(artifact(definition)).toCompletableFuture().join();
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                Exchange result = producer.send(CamelRouteCompiler.endpointUri(TENANT, definition.integrationId(),
                        receipt.deploymentId(), "in"),
                        exchange -> exchange.getMessage().setBody("unchanged"));
                assertTrue(!result.isFailed(), "an empty routing slip is a valid no-op");
                assertEquals("unchanged", result.getMessage().getBody());
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void dynamicRouterReevaluatesDestinationAfterEveryHop() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            IntegrationDefinition definition = dynamicRouterDefinition(2);
            var receipt = runtime.deploy(artifact(definition)).toCompletableFuture().join();
            String first = CamelRouteCompiler.endpointUri(TENANT, definition.integrationId(),
                    receipt.deploymentId(), "first");
            String second = CamelRouteCompiler.endpointUri(TENANT, definition.integrationId(),
                    receipt.deploymentId(), "second");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(first).process(exchange -> {
                        exchange.getMessage().setHeader("visited", "first");
                        exchange.getMessage().setHeader("wayang.next", "second");
                    });
                    from(second).process(exchange -> {
                        assertEquals("first", exchange.getMessage().getHeader("visited"));
                        exchange.getMessage().setHeader("visited", "first,second");
                        // No next destination: the dynamic router must terminate normally.
                    }).to("mock:dynamic-router-complete");
                }
            });
            MockEndpoint complete = runtime.camelContext()
                    .getEndpoint("mock:dynamic-router-complete", MockEndpoint.class);
            complete.expectedMessageCount(1);
            complete.expectedBodiesReceived("dynamic-payload");
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                Exchange result = producer.send(CamelRouteCompiler.endpointUri(TENANT, definition.integrationId(),
                        receipt.deploymentId(), "in"), exchange -> {
                    exchange.getMessage().setBody("dynamic-payload");
                    exchange.getMessage().setHeader("wayang.next", "first");
                });
                assertTrue(!result.isFailed(), "dynamic routing should terminate when the next header is absent");
                complete.assertIsSatisfied();
                assertEquals("first,second", result.getMessage().getHeader("visited"));
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void dynamicRouterRejectsUnapprovedEndpointBeforeDispatch() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            IntegrationDefinition definition = dynamicRouterDefinition(3);
            var receipt = runtime.deploy(artifact(definition)).toCompletableFuture().join();
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                Exchange result = producer.send(CamelRouteCompiler.endpointUri(TENANT, definition.integrationId(),
                        receipt.deploymentId(), "in"), exchange ->
                        exchange.getMessage().setHeader("wayang.next", "not-allowed"));
                assertTrue(result.isFailed());
                assertTrue(result.getException().getMessage().contains("not in the deployment allowlist"));
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void dynamicRouterFailsClosedWhenHopLimitIsExceeded() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            IntegrationDefinition definition = dynamicRouterDefinition(1);
            var receipt = runtime.deploy(artifact(definition)).toCompletableFuture().join();
            String first = CamelRouteCompiler.endpointUri(TENANT, definition.integrationId(),
                    receipt.deploymentId(), "first");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(first).process(exchange -> exchange.getMessage().setHeader("wayang.next", "first"));
                }
            });
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                Exchange result = producer.send(CamelRouteCompiler.endpointUri(TENANT, definition.integrationId(),
                        receipt.deploymentId(), "in"), exchange ->
                        exchange.getMessage().setHeader("wayang.next", "first"));
                assertTrue(result.isFailed());
                assertTrue(result.getException().getMessage().contains("maximum hop count"));
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void compilerRejectsRoutingSlipUnknownEndpointAndOversizedSlip() {
        IntegrationDefinition unknown = routingSlipDefinition("missing");
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            assertThrows(CompletionException.class,
                    () -> runtime.deploy(artifact(unknown)).toCompletableFuture().join());
        }
        IntegrationDefinition tooMany = new IntegrationDefinition(1, "long-slip", "1",
                endpoints(), List.of(new RouteDefinition("route", "in", "slip",
                List.of(new RouteNode("slip", "wayang.routing-slip",
                        Map.of("endpointIds", String.join(",", java.util.Collections.nCopies(33, "first"))), null)),
                List.of(), POLICY)));
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            assertThrows(CompletionException.class,
                    () -> runtime.deploy(artifact(tooMany)).toCompletableFuture().join());
        }
    }

    private static IntegrationDefinition routingSlipDefinition() {
        return routingSlipDefinition("first,second");
    }

    private static IntegrationDefinition routingSlipDefinition(String endpointIds) {
        return new IntegrationDefinition(1, "routing-slip", "1", endpoints(),
                List.of(new RouteDefinition("routing-slip-route", "in", "slip",
                        List.of(new RouteNode("slip", "wayang.routing-slip",
                                Map.of("endpointIds", endpointIds), null)), List.of(), POLICY)));
    }

    private static IntegrationDefinition dynamicRouterDefinition(int maxHops) {
        return new IntegrationDefinition(1, "dynamic-router", "1", endpoints(),
                List.of(new RouteDefinition("dynamic-router-route", "in", "router",
                        List.of(new RouteNode("router", "wayang.dynamic-router",
                                Map.of("destinationHeader", "wayang.next",
                                        "allowedEndpointIds", "first,second",
                                        "maxHops", Integer.toString(maxHops)), null)), List.of(), POLICY)));
    }

    private static List<EndpointDefinition> endpoints() {
        return List.of(
                new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                new EndpointDefinition("first", "direct", EndpointRole.PRODUCER, Map.of(), Map.of()),
                new EndpointDefinition("second", "direct", EndpointRole.PRODUCER, Map.of(), Map.of()));
    }

    private static IntegrationArtifact artifact(IntegrationDefinition definition) {
        String json = CanonicalIntegrationJson.serialize(definition);
        return new IntegrationArtifact(definition.integrationId(), TENANT, definition.version(),
                definition.schemaVersion(), CanonicalIntegrationJson.sha256(json), json);
    }
}
