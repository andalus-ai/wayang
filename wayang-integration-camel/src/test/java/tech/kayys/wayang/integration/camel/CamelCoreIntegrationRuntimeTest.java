package tech.kayys.wayang.integration.camel;

import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;
import tech.kayys.wayang.integration.ir.EndpointDefinition;
import tech.kayys.wayang.integration.ir.EndpointRole;
import tech.kayys.wayang.integration.ir.FileEndpointConfiguration;
import tech.kayys.wayang.integration.ir.ErrorPolicy;
import tech.kayys.wayang.integration.ir.IntegrationDefinition;
import tech.kayys.wayang.integration.ir.RetryPolicy;
import tech.kayys.wayang.integration.ir.RouteDefinition;
import tech.kayys.wayang.integration.ir.RouteNode;
import tech.kayys.wayang.integration.ir.CanonicalIntegrationJson;
import tech.kayys.wayang.integration.ir.ConditionExpression;
import tech.kayys.wayang.integration.ir.ConditionExpressionKind;
import tech.kayys.wayang.integration.ir.RouteEdge;
import tech.kayys.wayang.integration.spi.runtime.DeploymentStatus;
import tech.kayys.wayang.integration.spi.runtime.IntegrationArtifact;
import tech.kayys.wayang.integration.spi.runtime.IntegrationFailureException;
import tech.kayys.wayang.integration.spi.runtime.RuntimeConfiguration;
import tech.kayys.wayang.integration.camel.storage.FileSystemFileStoragePolicyResolver;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;

import java.lang.reflect.Modifier;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CamelCoreIntegrationRuntimeTest {
    @Test
    void configuresBoundedGracefulShutdownTimeout() {
        try (CamelCoreIntegrationRuntime runtime = new CamelCoreIntegrationRuntime(
                new RuntimeConfiguration(Map.of("runtime.shutdown-timeout-seconds", "12")))) {
            assertEquals(12L, runtime.camelContext().getShutdownStrategy().getTimeout());
        }
    }

    @Test
    void rejectsInvalidGracefulShutdownTimeout() {
        for (String value : List.of("0", "301", "-1", "forever")) {
            assertThrows(IllegalArgumentException.class, () ->
                    new CamelCoreIntegrationRuntime(new RuntimeConfiguration(
                            Map.of("runtime.shutdown-timeout-seconds", value))));
        }
    }

    @Test
    void closeStopsRuntimeAndMarksInMemoryDeploymentsStopped() {
        CamelCoreIntegrationRuntime runtime = new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty());
        var receipt = runtime.deploy(artifact(definition())).toCompletableFuture().join();
        runtime.close();
        assertEquals(DeploymentStatus.STOPPED, runtime.status(receipt.deploymentId()).orElseThrow());
        assertThrows(CompletionException.class, () -> runtime.deploy(artifact(definition()))
                .toCompletableFuture().join());
        runtime.close();
    }

    @Test
    void publicRuntimeApiDoesNotExposeCamelContextOrInvocationHandles() throws NoSuchFieldException {
        assertThrows(NoSuchMethodException.class,
                () -> CamelCoreIntegrationRuntime.class.getMethod("camelContext"));

        var contextField = CamelCoreIntegrationRuntime.class.getDeclaredField("camelContext");
        assertTrue(Modifier.isPrivate(contextField.getModifiers()));

        assertTrue(java.util.Arrays.stream(CamelCoreIntegrationRuntime.class.getMethods())
                .flatMap(method -> java.util.stream.Stream.concat(
                        java.util.stream.Stream.of(method.getReturnType()),
                        java.util.Arrays.stream(method.getParameterTypes())))
                .noneMatch(type -> type.getName().startsWith("org.apache.camel.")));
    }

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
            runtime.undeploy(receipt.deploymentId()).toCompletableFuture().join();
        }
    }

    @Test
    void undeployWaitsForAnInFlightDirectExchangeToDrain() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var receipt = runtime.deploy(artifact(definition())).toCompletableFuture().join();
            String sourceUri = CamelRouteCompiler.endpointUri(
                    "tenant-a", "orders", receipt.deploymentId(), "in");
            String targetUri = CamelRouteCompiler.endpointUri(
                    "tenant-a", "orders", receipt.deploymentId(), "out");
            CountDownLatch exchangeEntered = new CountDownLatch(1);
            CountDownLatch releaseExchange = new CountDownLatch(1);
            ExecutorService executor = Executors.newFixedThreadPool(2);
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                runtime.camelContext().addRoutes(new RouteBuilder() {
                    @Override
                    public void configure() {
                        from(targetUri).routeId("test-drain-target-" + receipt.deploymentId())
                                .process(exchange -> {
                                    exchangeEntered.countDown();
                                    if (!releaseExchange.await(5, TimeUnit.SECONDS)) {
                                        throw new IllegalStateException("test exchange release timed out");
                                    }
                                });
                    }
                });

                Future<?> dispatch = executor.submit(() -> producer.sendBody(sourceUri, "payload"));
                assertTrue(exchangeEntered.await(5, TimeUnit.SECONDS),
                        "exchange must enter the downstream processor");

                CountDownLatch undeployStarted = new CountDownLatch(1);
                Future<?> undeploy = executor.submit(() -> {
                    undeployStarted.countDown();
                    runtime.undeploy(receipt.deploymentId()).toCompletableFuture().join();
                });
                assertTrue(undeployStarted.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (runtime.status(receipt.deploymentId()).orElseThrow() != DeploymentStatus.STOPPING
                        && !undeploy.isDone() && System.nanoTime() < deadline) {
                    Thread.onSpinWait();
                }
                assertEquals(DeploymentStatus.STOPPING,
                        runtime.status(receipt.deploymentId()).orElseThrow());
                assertTrue(!undeploy.isDone(),
                        "undeploy must not report completion while the exchange is still in flight");

                releaseExchange.countDown();
                dispatch.get(5, TimeUnit.SECONDS);
                undeploy.get(5, TimeUnit.SECONDS);
                assertEquals(DeploymentStatus.STOPPED,
                        runtime.status(receipt.deploymentId()).orElseThrow());
            } finally {
                releaseExchange.countDown();
                producer.stop();
                executor.shutdownNow();
                assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS),
                        "test executor must terminate");
            }
        }
    }

    @Test
    void keepsSameIntegrationDeploymentsIsolatedAcrossTenants() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            IntegrationDefinition definition = definition();
            var tenantA = runtime.deploy(artifact(definition, "tenant-a")).toCompletableFuture().join();
            var tenantB = runtime.deploy(artifact(definition, "tenant-b")).toCompletableFuture().join();

            String sourceA = CamelRouteCompiler.endpointUri(
                    "tenant-a", "orders", tenantA.deploymentId(), "in");
            String targetA = CamelRouteCompiler.endpointUri(
                    "tenant-a", "orders", tenantA.deploymentId(), "out");
            String sourceB = CamelRouteCompiler.endpointUri(
                    "tenant-b", "orders", tenantB.deploymentId(), "in");
            String targetB = CamelRouteCompiler.endpointUri(
                    "tenant-b", "orders", tenantB.deploymentId(), "out");

            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(targetA).routeId("test-tenant-a-" + tenantA.deploymentId())
                            .to("mock:tenant-a-target");
                    from(targetB).routeId("test-tenant-b-" + tenantB.deploymentId())
                            .to("mock:tenant-b-target");
                }
            });

            MockEndpoint tenantATarget =
                    runtime.camelContext().getEndpoint("mock:tenant-a-target", MockEndpoint.class);
            MockEndpoint tenantBTarget =
                    runtime.camelContext().getEndpoint("mock:tenant-b-target", MockEndpoint.class);
            tenantATarget.expectedBodiesReceived("tenant-a-message");
            tenantBTarget.expectedBodiesReceived("tenant-b-message");

            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBody(sourceA, "tenant-a-message");
                producer.sendBody(sourceB, "tenant-b-message");
                tenantATarget.assertIsSatisfied();
                tenantBTarget.assertIsSatisfied();
            } finally {
                producer.stop();
            }

            runtime.undeploy(tenantA.deploymentId()).toCompletableFuture().join();
            assertEquals(DeploymentStatus.STOPPED,
                    runtime.status(tenantA.deploymentId()).orElseThrow());
            assertEquals(DeploymentStatus.ACTIVE,
                    runtime.status(tenantB.deploymentId()).orElseThrow());
        }
    }

    @Test
    void repeatedDeployOfSameActiveArtifactReturnsOriginalReceipt() {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            IntegrationArtifact artifact = artifact(definition());

            var first = runtime.deploy(artifact).toCompletableFuture().join();
            var retry = runtime.deploy(artifact).toCompletableFuture().join();

            assertEquals(first, retry);
            assertEquals(1, runtime.camelContext().getRoutes().stream()
                    .filter(route -> route.getId().startsWith("wayang-"))
                    .count());
        }
    }

    @Test
    void rejectsDifferentArtifactForSameActiveTenantIntegrationVersion() {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            IntegrationDefinition original = definition();
            IntegrationDefinition changed = new IntegrationDefinition(
                    original.schemaVersion(), original.integrationId(), original.version(),
                    original.endpoints(),
                    List.of(new RouteDefinition("changed-route", original.routes().getFirst().sourceEndpointId(),
                            original.routes().getFirst().startNodeId(), original.routes().getFirst().nodes(),
                            original.routes().getFirst().edges(), original.routes().getFirst().errorPolicy())));

            runtime.deploy(artifact(original)).toCompletableFuture().join();

            assertThrows(CompletionException.class,
                    () -> runtime.deploy(artifact(changed)).toCompletableFuture().join());
            assertEquals(1, runtime.camelContext().getRoutes().stream()
                    .filter(route -> route.getId().startsWith("wayang-"))
                    .count());
        }
    }

    @Test
    void redeployAfterUndeployCreatesANewDeployment() {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            IntegrationArtifact artifact = artifact(definition());
            var first = runtime.deploy(artifact).toCompletableFuture().join();
            runtime.undeploy(first.deploymentId()).toCompletableFuture().join();

            var second = runtime.deploy(artifact).toCompletableFuture().join();

            assertTrue(!first.deploymentId().equals(second.deploymentId()));
            assertEquals(DeploymentStatus.ACTIVE, runtime.status(second.deploymentId()).orElseThrow());
        }
    }

    @Test
    void undeployRecoversAfterPartialExternalRouteRemoval() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            IntegrationDefinition definition = twoRouteDefinition();
            var receipt = runtime.deploy(artifact(definition)).toCompletableFuture().join();
            List<String> routeIds = runtime.camelContext().getRoutes().stream()
                    .map(route -> route.getId())
                    .filter(id -> id.startsWith("wayang-"))
                    .toList();
            assertEquals(2, routeIds.size());

            String externallyRemovedRouteId = routeIds.getFirst();
            runtime.camelContext().getRouteController().stopRoute(externallyRemovedRouteId);
            assertTrue(runtime.camelContext().removeRoute(externallyRemovedRouteId));
            runtime.undeploy(receipt.deploymentId()).toCompletableFuture().join();

            assertEquals(DeploymentStatus.STOPPED, runtime.status(receipt.deploymentId()).orElseThrow());
            assertTrue(routeIds.stream().allMatch(id -> runtime.camelContext().getRoute(id) == null));
        }
    }

    @Test
    void rejectsValidJsonThatIsNotCanonicalBeforeCreatingDeployment() {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            String canonical = CanonicalIntegrationJson.serialize(definition());
            String nonCanonical = canonical.replace(
                    "{\"schemaVersion\":1,\"integrationId\":\"orders\"",
                    "{\"integrationId\":\"orders\",\"schemaVersion\":1");
            assertTrue(!canonical.equals(nonCanonical));
            IntegrationArtifact artifact = new IntegrationArtifact("orders", "tenant-a", "1.0.0", 1,
                    CanonicalIntegrationJson.sha256(nonCanonical), nonCanonical);

            assertThrows(java.util.concurrent.CompletionException.class,
                    () -> runtime.deploy(artifact).toCompletableFuture().join());
            assertTrue(runtime.camelContext().getRoutes().isEmpty());
        }
    }

    @Test
    void closeIsIdempotentAndRejectsFurtherLifecycleChanges() {
        CamelCoreIntegrationRuntime runtime =
                new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty());
        var receipt = runtime.deploy(artifact(definition())).toCompletableFuture().join();

        runtime.close();
        assertEquals(DeploymentStatus.STOPPED, runtime.status(receipt.deploymentId()).orElseThrow());

        runtime.close();
        assertThrows(java.util.concurrent.CompletionException.class,
                () -> runtime.deploy(artifact(definition())).toCompletableFuture().join());
        assertThrows(java.util.concurrent.CompletionException.class,
                () -> runtime.undeploy(receipt.deploymentId()).toCompletableFuture().join());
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
            assertThrows(CompletionException.class,
                    () -> runtime.deploy(artifact(invalid)).toCompletableFuture().join());
            assertTrue(runtime.camelContext().getRoutes().isEmpty());
        }
    }

    @Test
    void routesMatchingHeaderToConditionalBranchAndFallsBackForNonMatchingHeader() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            IntegrationDefinition definition = cbrDefinition("priority");
            var receipt = runtime.deploy(artifact(definition)).toCompletableFuture().join();
            assertTrue(runtime.descriptor().capabilities().contains("pattern:wayang.content-based-router"));
            assertTrue(runtime.descriptor().capabilities().contains("pattern:wayang.aggregator"));
            String sourceUri = CamelRouteCompiler.endpointUri("tenant-a", "orders",
                    receipt.deploymentId(), "in");
            String priorityUri = CamelRouteCompiler.endpointUri("tenant-a", "orders",
                    receipt.deploymentId(), "priority-out");
            String fallbackUri = CamelRouteCompiler.endpointUri("tenant-a", "orders",
                    receipt.deploymentId(), "fallback-out");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(priorityUri).routeId("cbr-priority-" + receipt.deploymentId())
                            .to("mock:cbr-priority");
                    from(fallbackUri).routeId("cbr-fallback-" + receipt.deploymentId())
                            .to("mock:cbr-fallback");
                }
            });

            MockEndpoint priority = runtime.camelContext().getEndpoint("mock:cbr-priority", MockEndpoint.class);
            MockEndpoint fallback = runtime.camelContext().getEndpoint("mock:cbr-fallback", MockEndpoint.class);
            priority.expectedBodiesReceived("priority-message");
            fallback.expectedBodiesReceived("fallback-message");

            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBodyAndHeaders(sourceUri, "priority-message", Map.of("x-order-tier", "priority"));
                producer.sendBodyAndHeaders(sourceUri, "fallback-message", Map.of("X-ORDER-TIER", "standard"));
                priority.assertIsSatisfied();
                fallback.assertIsSatisfied();
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void routesJsonBodyFieldsWithTypedEqualityAndExplicitDefault() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var receipt = runtime.deploy(artifact(jsonBodyCbrDefinition())).toCompletableFuture().join();
            String sourceUri = CamelRouteCompiler.endpointUri("tenant-a", "orders-json",
                    receipt.deploymentId(), "in");
            String priorityUri = CamelRouteCompiler.endpointUri("tenant-a", "orders-json",
                    receipt.deploymentId(), "priority-out");
            String fallbackUri = CamelRouteCompiler.endpointUri("tenant-a", "orders-json",
                    receipt.deploymentId(), "fallback-out");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(priorityUri).routeId("json-cbr-priority-" + receipt.deploymentId())
                            .to("mock:json-cbr-priority");
                    from(fallbackUri).routeId("json-cbr-fallback-" + receipt.deploymentId())
                            .to("mock:json-cbr-fallback");
                }
            });

            MockEndpoint priority = runtime.camelContext().getEndpoint(
                    "mock:json-cbr-priority", MockEndpoint.class);
            MockEndpoint fallback = runtime.camelContext().getEndpoint(
                    "mock:json-cbr-fallback", MockEndpoint.class);
            priority.expectedBodiesReceived("{\"order\":{\"priority\":\"high\"}}");
            fallback.expectedBodiesReceived(
                    "{\"order\":{\"priority\":\"low\"}}",
                    "{\"order\":{\"priority\":7}}",
                    "{\"order\":{}}");

            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBody(sourceUri, "{\"order\":{\"priority\":\"high\"}}");
                producer.sendBody(sourceUri, "{\"order\":{\"priority\":\"low\"}}");
                producer.sendBody(sourceUri, "{\"order\":{\"priority\":7}}");
                producer.sendBody(sourceUri, "{\"order\":{}}");
                priority.assertIsSatisfied();
                fallback.assertIsSatisfied();
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void malformedJsonBodyFailsTheExchangeInsteadOfSelectingDefault() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var receipt = runtime.deploy(artifact(jsonBodyCbrDefinition())).toCompletableFuture().join();
            String sourceUri = CamelRouteCompiler.endpointUri("tenant-a", "orders-json",
                    receipt.deploymentId(), "in");
            String fallbackUri = CamelRouteCompiler.endpointUri("tenant-a", "orders-json",
                    receipt.deploymentId(), "fallback-out");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(fallbackUri).routeId("json-cbr-fallback-" + receipt.deploymentId())
                            .to("mock:json-cbr-invalid-fallback");
                }
            });

            MockEndpoint fallback = runtime.camelContext().getEndpoint(
                    "mock:json-cbr-invalid-fallback", MockEndpoint.class);
            fallback.expectedMessageCount(0);
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                Exchange failed = producer.send(sourceUri, exchange ->
                        exchange.getMessage().setBody("{not-json}"));
                assertTrue(failed.isFailed());
                fallback.assertIsSatisfied();
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void missingAndNonStringHeadersSelectTheExplicitDefaultBranch() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var receipt = runtime.deploy(artifact(cbrDefinition("priority"))).toCompletableFuture().join();
            String sourceUri = CamelRouteCompiler.endpointUri("tenant-a", "orders",
                    receipt.deploymentId(), "in");
            String priorityUri = CamelRouteCompiler.endpointUri("tenant-a", "orders",
                    receipt.deploymentId(), "priority-out");
            String fallbackUri = CamelRouteCompiler.endpointUri("tenant-a", "orders",
                    receipt.deploymentId(), "fallback-out");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(priorityUri).routeId("cbr-priority-" + receipt.deploymentId())
                            .to("mock:cbr-priority");
                    from(fallbackUri).routeId("cbr-fallback-" + receipt.deploymentId())
                            .to("mock:cbr-fallback");
                }
            });

            MockEndpoint priority = runtime.camelContext().getEndpoint("mock:cbr-priority", MockEndpoint.class);
            MockEndpoint fallback = runtime.camelContext().getEndpoint("mock:cbr-fallback", MockEndpoint.class);
            priority.expectedMessageCount(0);
            fallback.expectedBodiesReceived("missing-header", "numeric-header");

            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBody(sourceUri, "missing-header");
                producer.sendBodyAndHeaders(sourceUri, "numeric-header", Map.of("X-Order-Tier", 7));
                priority.assertIsSatisfied();
                fallback.assertIsSatisfied();
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void firstMatchingDeclaredBranchWinsAndOnlyOneBranchReceivesTheExchange() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var receipt = runtime.deploy(artifact(overlappingCbrDefinition())).toCompletableFuture().join();
            String sourceUri = CamelRouteCompiler.endpointUri("tenant-a", "orders",
                    receipt.deploymentId(), "in");
            String firstUri = CamelRouteCompiler.endpointUri("tenant-a", "orders",
                    receipt.deploymentId(), "first-out");
            String secondUri = CamelRouteCompiler.endpointUri("tenant-a", "orders",
                    receipt.deploymentId(), "second-out");
            String fallbackUri = CamelRouteCompiler.endpointUri("tenant-a", "orders",
                    receipt.deploymentId(), "fallback-out");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(firstUri).routeId("cbr-first-" + receipt.deploymentId()).to("mock:cbr-first");
                    from(secondUri).routeId("cbr-second-" + receipt.deploymentId()).to("mock:cbr-second");
                    from(fallbackUri).routeId("cbr-default-" + receipt.deploymentId()).to("mock:cbr-default");
                }
            });

            MockEndpoint first = runtime.camelContext().getEndpoint("mock:cbr-first", MockEndpoint.class);
            MockEndpoint second = runtime.camelContext().getEndpoint("mock:cbr-second", MockEndpoint.class);
            MockEndpoint fallback = runtime.camelContext().getEndpoint("mock:cbr-default", MockEndpoint.class);
            first.expectedBodiesReceived("selected");
            second.expectedMessageCount(0);
            fallback.expectedMessageCount(0);

            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBodyAndHeaders(sourceUri, "selected", Map.of("X-Order-Tier", "priority"));
                first.assertIsSatisfied();
                second.assertIsSatisfied();
                fallback.assertIsSatisfied();
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void conditionOperandsRemainLiteralAndUseExactStringEquality() throws Exception {
        String hostileLookingValue = "${body} || ${header.secret} | direct:other";
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var receipt = runtime.deploy(artifact(cbrDefinition(hostileLookingValue)))
                    .toCompletableFuture().join();
            String sourceUri = CamelRouteCompiler.endpointUri("tenant-a", "orders",
                    receipt.deploymentId(), "in");
            String priorityUri = CamelRouteCompiler.endpointUri("tenant-a", "orders",
                    receipt.deploymentId(), "priority-out");
            String fallbackUri = CamelRouteCompiler.endpointUri("tenant-a", "orders",
                    receipt.deploymentId(), "fallback-out");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(priorityUri).routeId("cbr-priority-" + receipt.deploymentId())
                            .to("mock:cbr-priority");
                    from(fallbackUri).routeId("cbr-fallback-" + receipt.deploymentId())
                            .to("mock:cbr-fallback");
                }
            });

            MockEndpoint priority = runtime.camelContext().getEndpoint("mock:cbr-priority", MockEndpoint.class);
            MockEndpoint fallback = runtime.camelContext().getEndpoint("mock:cbr-fallback", MockEndpoint.class);
            priority.expectedBodiesReceived("literal-match");
            fallback.expectedBodiesReceived("case-mismatch");

            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBodyAndHeaders(sourceUri, "literal-match",
                        Map.of("X-Order-Tier", hostileLookingValue));
                producer.sendBodyAndHeaders(sourceUri, "case-mismatch",
                        Map.of("X-Order-Tier", hostileLookingValue.toUpperCase(java.util.Locale.ROOT)));
                priority.assertIsSatisfied();
                fallback.assertIsSatisfied();
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void retriesTransientFailuresWithinTheConfiguredTotalAttemptCount() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            ErrorPolicy policy = new ErrorPolicy(new RetryPolicy(3, 0, 0, 1.0d, false), null, true);
            IntegrationDefinition definition = retryDefinition("transient-retry", policy);
            var receipt = runtime.deploy(artifact(definition)).toCompletableFuture().join();
            String sourceUri = CamelRouteCompiler.endpointUri("tenant-a", "transient-retry",
                    receipt.deploymentId(), "in");
            String targetUri = CamelRouteCompiler.endpointUri("tenant-a", "transient-retry",
                    receipt.deploymentId(), "out");
            AtomicInteger attempts = new AtomicInteger();

            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(targetUri).routeId("transient-retry-target-" + receipt.deploymentId())
                            .errorHandler(noErrorHandler())
                            .process(exchange -> {
                                if (attempts.incrementAndGet() < 3) {
                                    throw IntegrationFailureException.transientFailure(
                                            "temporary downstream failure", null);
                                }
                            })
                            .to("mock:transient-retry-success");
                }
            });

            MockEndpoint success = runtime.camelContext()
                    .getEndpoint("mock:transient-retry-success", MockEndpoint.class);
            success.expectedBodiesReceived("retry-me");
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBody(sourceUri, "retry-me");
                success.assertIsSatisfied();
                assertEquals(3, attempts.get(), "maxAttempts includes the initial invocation");
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void appliesCappedExponentialBackoffAndStopsAtAttemptBudget() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            ErrorPolicy policy = new ErrorPolicy(new RetryPolicy(3, 25, 40, 2.0d, false), null, true);
            IntegrationDefinition definition = retryDefinition("exponential-backoff", policy);
            var receipt = runtime.deploy(artifact(definition)).toCompletableFuture().join();
            String sourceUri = CamelRouteCompiler.endpointUri("tenant-a", "exponential-backoff",
                    receipt.deploymentId(), "in");
            String targetUri = CamelRouteCompiler.endpointUri("tenant-a", "exponential-backoff",
                    receipt.deploymentId(), "out");
            AtomicInteger attempts = new AtomicInteger();
            List<Long> attemptTimes = new ArrayList<>();

            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(targetUri).routeId("exponential-backoff-target-" + receipt.deploymentId())
                            .errorHandler(noErrorHandler())
                            .process(exchange -> {
                                attemptTimes.add(System.nanoTime());
                                attempts.incrementAndGet();
                                throw IntegrationFailureException.transientFailure(
                                        "temporary failure until exhausted", null);
                            });
                }
            });

            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                Exchange result = producer.send(sourceUri,
                        exchange -> exchange.getMessage().setBody("exhaust-me"));
                assertTrue(result.isFailed());
                assertEquals(3, attempts.get(), "maxAttempts includes the initial invocation");
                assertEquals(3, attemptTimes.size());
                long firstDelayMillis = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(
                        attemptTimes.get(1) - attemptTimes.get(0));
                long secondDelayMillis = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(
                        attemptTimes.get(2) - attemptTimes.get(1));
                assertTrue(firstDelayMillis >= 15,
                        "first redelivery should observe the configured initial delay");
                assertTrue(secondDelayMillis >= 28,
                        "second redelivery should observe exponential delay capped at 40ms");
                assertTrue(secondDelayMillis < 1_000,
                        "backoff must remain bounded rather than stalling the test indefinitely");
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void nestedDirectRouteUsesOnlyTheCalledRoutesRetryBudget() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            ErrorPolicy callerPolicy = defaultPolicy();
            ErrorPolicy calleePolicy = new ErrorPolicy(new RetryPolicy(3, 0, 0, 1.0d, false), null, true);
            IntegrationDefinition definition = nestedRetryDefinition(
                    "nested-direct-retry", callerPolicy, calleePolicy);
            var receipt = runtime.deploy(artifact(definition)).toCompletableFuture().join();
            String sourceUri = CamelRouteCompiler.endpointUri("tenant-a", "nested-direct-retry",
                    receipt.deploymentId(), "in");
            String targetUri = CamelRouteCompiler.endpointUri("tenant-a", "nested-direct-retry",
                    receipt.deploymentId(), "out");
            AtomicInteger attempts = new AtomicInteger();

            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(targetUri).routeId("nested-retry-target-" + receipt.deploymentId())
                            .errorHandler(noErrorHandler())
                            .process(exchange -> {
                                if (attempts.incrementAndGet() < 3) {
                                    throw IntegrationFailureException.transientFailure(
                                            "temporary nested failure", null);
                                }
                            })
                            .to("mock:nested-retry-success");
                }
            });

            MockEndpoint success = runtime.camelContext()
                    .getEndpoint("mock:nested-retry-success", MockEndpoint.class);
            success.expectedBodiesReceived("nested-retry-me");
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBody(sourceUri, "nested-retry-me");
                success.assertIsSatisfied();
                assertEquals(3, attempts.get(),
                        "the called route owns the retry budget for its failed processing step");
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void rejectsCallerRetriesAroundNestedDirectDispatch() {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            ErrorPolicy callerPolicy = new ErrorPolicy(new RetryPolicy(3, 0, 0, 1.0d, false), null, true);
            IntegrationDefinition definition = nestedRetryDefinition(
                    "nested-direct-retry-rejected", callerPolicy, defaultPolicy());

            CompletionException failure = assertThrows(CompletionException.class,
                    () -> runtime.deploy(artifact(definition)).toCompletableFuture().join());
            assertTrue(failure.getCause().getMessage().contains(
                    "Retry cannot be configured on a route that dispatches to another compiled Direct route"));
            assertTrue(runtime.camelContext().getRoutes().isEmpty(),
                    "invalid retry topology must be rejected before route installation");
        }
    }

    @Test
    void retriesTransientFailureWrappedByDownstreamException() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            ErrorPolicy policy = new ErrorPolicy(new RetryPolicy(3, 0, 0, 1.0d, false), null, true);
            IntegrationDefinition definition = retryDefinition("wrapped-transient-retry", policy);
            var receipt = runtime.deploy(artifact(definition)).toCompletableFuture().join();
            String sourceUri = CamelRouteCompiler.endpointUri("tenant-a", "wrapped-transient-retry",
                    receipt.deploymentId(), "in");
            String targetUri = CamelRouteCompiler.endpointUri("tenant-a", "wrapped-transient-retry",
                    receipt.deploymentId(), "out");
            AtomicInteger attempts = new AtomicInteger();

            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(targetUri).routeId("wrapped-transient-target-" + receipt.deploymentId())
                            .errorHandler(noErrorHandler())
                            .process(exchange -> {
                                if (attempts.incrementAndGet() < 3) {
                                    throw new IllegalStateException("downstream wrapper",
                                            IntegrationFailureException.transientFailure(
                                                    "temporary downstream failure", null));
                                }
                            })
                            .to("mock:wrapped-transient-success");
                }
            });

            MockEndpoint success = runtime.camelContext()
                    .getEndpoint("mock:wrapped-transient-success", MockEndpoint.class);
            success.expectedBodiesReceived("retry-wrapped");
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBody(sourceUri, "retry-wrapped");
                success.assertIsSatisfied();
                assertEquals(3, attempts.get(),
                        "transient classification must be found through the exception cause chain");
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void permanentAndUnclassifiedFailuresAreNeverRetried() throws Exception {
        assertFailureIsNotRetried(IntegrationFailureException.permanentFailure(
                "permanent validation failure", null), "permanent-retry");
        assertFailureIsNotRetried(new IllegalStateException("unclassified failure"), "unclassified-retry");
    }

    private static void assertFailureIsNotRetried(RuntimeException failure, String integrationId)
            throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            ErrorPolicy policy = new ErrorPolicy(new RetryPolicy(4, 0, 0, 1.0d, false), null, true);
            var receipt = runtime.deploy(artifact(retryDefinition(integrationId, policy)))
                    .toCompletableFuture().join();
            String sourceUri = CamelRouteCompiler.endpointUri("tenant-a", integrationId,
                    receipt.deploymentId(), "in");
            String targetUri = CamelRouteCompiler.endpointUri("tenant-a", integrationId,
                    receipt.deploymentId(), "out");
            AtomicInteger attempts = new AtomicInteger();

            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(targetUri).routeId(integrationId + "-target-" + receipt.deploymentId())
                            .errorHandler(noErrorHandler())
                            .process(exchange -> {
                                attempts.incrementAndGet();
                                throw failure;
                            });
                }
            });

            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                Exchange result = producer.send(sourceUri, exchange -> exchange.getMessage().setBody("fail"));
                assertTrue(result.isFailed());
                assertEquals(1, attempts.get());
            } finally {
                producer.stop();
            }
        }
    }


    @Test
    void deploysFileConsumerAndProcessesEachFileOncePerRuntime(@TempDir Path temporary) throws Exception {
        Path root = Files.createDirectory(temporary.resolve("file-in"));
        Files.writeString(root.resolve("orders.csv"), "order_id\\n42\\n");
        var resolver = new FileSystemFileStoragePolicyResolver(List.of(
                new FileSystemFileStoragePolicyResolver.StoragePolicy(
                        "tenant-a", "file-policy", root, 1024, 10, true, false)));
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty(), resolver)) {
            assertTrue(runtime.descriptor().capabilities().contains("endpoint:file.consumer"));
            var receipt = runtime.deploy(artifact(fileConsumerDefinition())).toCompletableFuture().join();
            String targetUri = CamelRouteCompiler.endpointUri(
                    "tenant-a", "file-import", receipt.deploymentId(), "out");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override public void configure() {
                    from(targetUri).routeId("file-consumer-test-target-" + receipt.deploymentId())
                            .to("mock:file-consumer-output");
                }
            });
            MockEndpoint output = runtime.camelContext().getEndpoint(
                    "mock:file-consumer-output", MockEndpoint.class);
            output.expectedMessageCount(1);
            output.setResultWaitTime(7000);
            output.assertIsSatisfied();
            assertArrayEquals("order_id\\n42\\n".getBytes(),
                    output.getExchanges().getFirst().getMessage().getBody(byte[].class));
            Thread.sleep(1200);
            assertEquals(1, output.getReceivedCounter(),
                    "a file must not be emitted again on every timer poll within one runtime");
        }
    }

    @Test
    void deploysFileProducerAndPublishesPayloadWithoutOverwriting(@TempDir Path temporary) throws Exception {
        Path root = Files.createDirectory(temporary.resolve("file-out"));
        Files.createDirectory(root.resolve("outbound"));
        var resolver = new FileSystemFileStoragePolicyResolver(List.of(
                new FileSystemFileStoragePolicyResolver.StoragePolicy(
                        "tenant-a", "file-policy", root, 1024, 10, false, true)));
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty(), resolver)) {
            var receipt = runtime.deploy(artifact(fileProducerDefinition())).toCompletableFuture().join();
            String sourceUri = CamelRouteCompiler.endpointUri(
                    "tenant-a", "file-export", receipt.deploymentId(), "in");
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBodyAndHeader(sourceUri, "exported", "CamelFileName", "result.txt");
                Exchange duplicate = producer.send(sourceUri, exchange -> {
                    exchange.getMessage().setBody("must-not-overwrite");
                    exchange.getMessage().setHeader("CamelFileName", "result.txt");
                });
                assertTrue(duplicate.isFailed());
            } finally {
                producer.stop();
            }
            assertEquals("exported", Files.readString(root.resolve("outbound/result.txt")));
            assertTrue(runtime.descriptor().capabilities().contains("endpoint:file.producer"));
            runtime.undeploy(receipt.deploymentId()).toCompletableFuture().join();
        }
    }

    @Test
    void refusesFileDeploymentWithoutAnOperatorStorageResolver(@TempDir Path temporary) throws Exception {
        IntegrationDefinition definition = fileProducerDefinition();
        try (CamelCoreIntegrationRuntime runtime = new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            assertThrows(CompletionException.class, () -> runtime.deploy(artifact(definition))
                    .toCompletableFuture().join());
        }
    }

    private static IntegrationDefinition fileConsumerDefinition() {
        var file = new FileEndpointConfiguration("file-policy", "",
                FileEndpointConfiguration.Operation.READ, "*.csv", 1024, 10, false);
        return new IntegrationDefinition(5, "file-import", "1.0.0",
                List.of(
                        new EndpointDefinition("files", "file", EndpointRole.CONSUMER, Map.of(), Map.of(),
                                null, null, file, null),
                        new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("file-import-route", "files", "send",
                        List.of(new RouteNode("send", "wayang.send", Map.of(), "out")),
                        List.of(), defaultPolicy())));
    }

    private static IntegrationDefinition fileProducerDefinition() {
        var file = new FileEndpointConfiguration("file-policy", "outbound",
                FileEndpointConfiguration.Operation.WRITE, "*.txt", 1024, 10, false);
        return new IntegrationDefinition(5, "file-export", "1.0.0",
                List.of(
                        new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("files", "file", EndpointRole.PRODUCER, Map.of(), Map.of(),
                                null, null, file, null)),
                List.of(new RouteDefinition("file-export-route", "in", "send",
                        List.of(new RouteNode("send", "wayang.send", Map.of(), "files")),
                        List.of(), defaultPolicy())));
    }

    private static IntegrationDefinition jsonBodyCbrDefinition() {
        ConditionExpression condition = new ConditionExpression(
                "priority-json", ConditionExpressionKind.BODY_JSON_PATH_EQUALS,
                null, "$.order.priority", Character.toString('"') + "high" + '"');
        return new IntegrationDefinition(6, "orders-json", "6.0.0",
                List.of(
                        new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("priority-out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of()),
                        new EndpointDefinition("fallback-out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("orders-json-cbr-route", "in", "router",
                        List.of(
                                new RouteNode("router", CamelRouteCompiler.CBR_PATTERN, Map.of(), null),
                                new RouteNode("priority-send", "wayang.send", Map.of(), "priority-out"),
                                new RouteNode("fallback-send", "wayang.send", Map.of(), "fallback-out")),
                        List.of(
                                new RouteEdge("router", "priority-send", null, "priority-json", false),
                                new RouteEdge("router", "fallback-send", null, null, true)),
                        defaultPolicy())),
                List.of(condition));
    }

    private static IntegrationDefinition overlappingCbrDefinition() {
        return new IntegrationDefinition(3, "orders", "3.0.0",
                List.of(
                        new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("first-out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of()),
                        new EndpointDefinition("second-out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of()),
                        new EndpointDefinition("fallback-out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("orders-cbr-overlap", "in", "router",
                        List.of(
                                new RouteNode("router", CamelRouteCompiler.CBR_PATTERN, Map.of(), null),
                                new RouteNode("first-send", "wayang.send", Map.of(), "first-out"),
                                new RouteNode("second-send", "wayang.send", Map.of(), "second-out"),
                                new RouteNode("fallback-send", "wayang.send", Map.of(), "fallback-out")),
                        List.of(
                                new RouteEdge("router", "first-send", null, "first-condition", false),
                                new RouteEdge("router", "second-send", null, "second-condition", false),
                                new RouteEdge("router", "fallback-send", null, null, true)),
                        defaultPolicy())),
                List.of(
                        new ConditionExpression("first-condition", ConditionExpressionKind.HEADER_EQUALS,
                                "X-Order-Tier", "priority"),
                        new ConditionExpression("second-condition", ConditionExpressionKind.HEADER_EQUALS,
                                "X-Order-Tier", "priority")));
    }

    @Test
    void multicastDeliversAnIndependentCopyToEveryDeclaredRecipient() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            IntegrationDefinition definition = fanOutDefinition(CamelRouteCompiler.MULTICAST_PATTERN, Map.of());
            var receipt = runtime.deploy(artifact(definition)).toCompletableFuture().join();
            String source = CamelRouteCompiler.endpointUri("tenant-a", "orders", receipt.deploymentId(), "in");
            String first = CamelRouteCompiler.endpointUri("tenant-a", "orders", receipt.deploymentId(), "out-a");
            String second = CamelRouteCompiler.endpointUri("tenant-a", "orders", receipt.deploymentId(), "out-b");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(first).routeId("multicast-a-" + receipt.deploymentId()).to("mock:multicast-a");
                    from(second).routeId("multicast-b-" + receipt.deploymentId()).to("mock:multicast-b");
                }
            });
            MockEndpoint a = runtime.camelContext().getEndpoint("mock:multicast-a", MockEndpoint.class);
            MockEndpoint b = runtime.camelContext().getEndpoint("mock:multicast-b", MockEndpoint.class);
            a.expectedBodiesReceived("broadcast");
            b.expectedBodiesReceived("broadcast");
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBody(source, "broadcast");
                a.assertIsSatisfied();
                b.assertIsSatisfied();
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void recipientListDispatchesOnlyToItsDeclaredAllowlistedRecipients() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            IntegrationDefinition definition = fanOutDefinition(CamelRouteCompiler.RECIPIENT_LIST_PATTERN,
                    Map.of("parallelProcessing", "true", "stopOnException", "true", "timeoutMillis", "5000"));
            var receipt = runtime.deploy(artifact(definition)).toCompletableFuture().join();
            String source = CamelRouteCompiler.endpointUri("tenant-a", "orders", receipt.deploymentId(), "in");
            String first = CamelRouteCompiler.endpointUri("tenant-a", "orders", receipt.deploymentId(), "out-a");
            String second = CamelRouteCompiler.endpointUri("tenant-a", "orders", receipt.deploymentId(), "out-b");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(first).routeId("recipient-a-" + receipt.deploymentId()).to("mock:recipient-a");
                    from(second).routeId("recipient-b-" + receipt.deploymentId()).to("mock:recipient-b");
                }
            });
            MockEndpoint a = runtime.camelContext().getEndpoint("mock:recipient-a", MockEndpoint.class);
            MockEndpoint b = runtime.camelContext().getEndpoint("mock:recipient-b", MockEndpoint.class);
            a.expectedBodiesReceived("targeted");
            b.expectedBodiesReceived("targeted");
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBody(source, "targeted");
                a.assertIsSatisfied();
                b.assertIsSatisfied();
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void multicastRejectsDuplicateAndUnboundedRecipientDefinitions() {
        IntegrationDefinition valid = fanOutDefinition(CamelRouteCompiler.MULTICAST_PATTERN, Map.of());
        RouteDefinition route = valid.routes().getFirst();
        IntegrationDefinition duplicate = new IntegrationDefinition(1, "orders", "1.0.0", valid.endpoints(),
                List.of(new RouteDefinition(route.routeId(), route.sourceEndpointId(), route.startNodeId(),
                        List.of(route.nodes().getFirst(), route.nodes().get(1),
                                new RouteNode("send-duplicate", "wayang.send", Map.of(), "out-a")),
                        List.of(new RouteEdge("fan-out", "send-a"), new RouteEdge("fan-out", "send-duplicate")),
                        route.errorPolicy())));
        assertThrows(IllegalArgumentException.class,
                () -> new CamelRouteCompiler().compile(duplicate, "tenant-a", "deployment-a"));
    }

    private static IntegrationDefinition fanOutDefinition(String pattern, Map<String, String> options) {
        return new IntegrationDefinition(1, "orders", "1.0.0",
                List.of(
                        new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("out-a", "direct", EndpointRole.PRODUCER, Map.of(), Map.of()),
                        new EndpointDefinition("out-b", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("orders-fan-out", "in", "fan-out",
                        List.of(
                                new RouteNode("fan-out", pattern, options, null),
                                new RouteNode("send-a", "wayang.send", Map.of(), "out-a"),
                                new RouteNode("send-b", "wayang.send", Map.of(), "out-b")),
                        List.of(new RouteEdge("fan-out", "send-a"), new RouteEdge("fan-out", "send-b")),
                        defaultPolicy())));
    }

    private static IntegrationDefinition cbrDefinition(String expectedValue) {
        ErrorPolicy errorPolicy = defaultPolicy();
        return new IntegrationDefinition(3, "orders", "3.0.0",
                List.of(
                        new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("priority-out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of()),
                        new EndpointDefinition("fallback-out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("orders-cbr-route", "in", "router",
                        List.of(
                                new RouteNode("router", CamelRouteCompiler.CBR_PATTERN, Map.of(), null),
                                new RouteNode("priority-send", "wayang.send", Map.of(), "priority-out"),
                                new RouteNode("fallback-send", "wayang.send", Map.of(), "fallback-out")),
                        List.of(
                                new RouteEdge("router", "priority-send", null, "priority-condition", false),
                                new RouteEdge("router", "fallback-send", null, null, true)),
                        errorPolicy)),
                List.of(new ConditionExpression("priority-condition",
                        ConditionExpressionKind.HEADER_EQUALS, "X-Order-Tier", expectedValue)));
    }

    private static IntegrationDefinition nestedRetryDefinition(
            String integrationId, ErrorPolicy callerPolicy, ErrorPolicy calleePolicy) {
        return new IntegrationDefinition(1, integrationId, "1.0.0",
                List.of(
                        new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("stage-in", "direct", EndpointRole.BIDIRECTIONAL, Map.of(), Map.of()),
                        new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(
                        new RouteDefinition(integrationId + "-caller", "in", "caller-send",
                                List.of(new RouteNode("caller-send", "wayang.send", Map.of(), "stage-in")),
                                List.of(), callerPolicy),
                        new RouteDefinition(integrationId + "-callee", "stage-in", "callee-send",
                                List.of(new RouteNode("callee-send", "wayang.send", Map.of(), "out")),
                                List.of(), calleePolicy)));
    }

    private static IntegrationDefinition retryDefinition(String integrationId, ErrorPolicy policy) {
        return new IntegrationDefinition(1, integrationId, "1.0.0",
                List.of(
                        new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition(integrationId + "-route", "in", "send",
                        List.of(new RouteNode("send", "wayang.send", Map.of(), "out")),
                        List.of(), policy)));
    }

    private static IntegrationDefinition definition() {
        ErrorPolicy errorPolicy = defaultPolicy();
        return new IntegrationDefinition(1, "orders", "1.0.0",
                List.of(
                        new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("orders-route", "in", "send-1",
                        List.of(new RouteNode("send-1", "wayang.send", Map.of(), "out")),
                        List.of(), errorPolicy)));
    }

    private static IntegrationDefinition twoRouteDefinition() {
        ErrorPolicy policy = defaultPolicy();
        return new IntegrationDefinition(1, "orders", "1.0.0",
                List.of(
                        new EndpointDefinition("in-1", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("out-1", "direct", EndpointRole.PRODUCER, Map.of(), Map.of()),
                        new EndpointDefinition("in-2", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("out-2", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(
                        new RouteDefinition("orders-route-1", "in-1", "send-1",
                                List.of(new RouteNode("send-1", "wayang.send", Map.of(), "out-1")),
                                List.of(), policy),
                        new RouteDefinition("orders-route-2", "in-2", "send-2",
                                List.of(new RouteNode("send-2", "wayang.send", Map.of(), "out-2")),
                                List.of(), policy)));
    }


    @Test
    void aggregatorGroupsInterleavedCorrelationKeysAndEmitsBoundedBodyLists() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var receipt = runtime.deploy(artifact(aggregatorDefinition(
                    "aggregate-grouped", "GROUPED_BODIES", 3, 5_000, 4, 10))).toCompletableFuture().join();
            String source = CamelRouteCompiler.endpointUri("tenant-a", "aggregate-grouped",
                    receipt.deploymentId(), "in");
            String target = CamelRouteCompiler.endpointUri("tenant-a", "aggregate-grouped",
                    receipt.deploymentId(), "out");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override public void configure() {
                    from(target).routeId("aggregate-grouped-target-" + receipt.deploymentId())
                            .to("mock:aggregate-grouped");
                }
            });
            MockEndpoint output = runtime.camelContext().getEndpoint("mock:aggregate-grouped", MockEndpoint.class);
            output.expectedMessageCount(2);
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBodyAndHeaders(source, "a-1", Map.of("X-Batch-ID", "batch-a"));
                producer.sendBodyAndHeaders(source, "b-1", Map.of("X-Batch-ID", "batch-b"));
                producer.sendBodyAndHeaders(source, "a-2", Map.of("X-Batch-ID", "batch-a"));
                producer.sendBodyAndHeaders(source, "b-2", Map.of("X-Batch-ID", "batch-b"));
                producer.sendBodyAndHeaders(source, "a-3", Map.of("X-Batch-ID", "batch-a"));
                producer.sendBodyAndHeaders(source, "b-3", Map.of("X-Batch-ID", "batch-b"));
                output.assertIsSatisfied();
                boolean batchA = false;
                boolean batchB = false;
                for (Exchange exchange : output.getExchanges()) {
                    String key = exchange.getMessage().getHeader("X-Batch-ID", String.class);
                    assertEquals(3, exchange.getMessage().getHeader("Wayang-Aggregation-Size", Integer.class));
                    assertEquals("size", exchange.getMessage().getHeader(
                            "Wayang-Aggregation-Completion-Reason", String.class));
                    if ("batch-a".equals(key)) {
                        assertEquals(List.of("a-1", "a-2", "a-3"), exchange.getMessage().getBody());
                        batchA = true;
                    } else if ("batch-b".equals(key)) {
                        assertEquals(List.of("b-1", "b-2", "b-3"), exchange.getMessage().getBody());
                        batchB = true;
                    }
                }
                assertTrue(batchA && batchB);
            } finally {
                producer.stop();
            }
        }
    }


    @Test
    void aggregatorReleasesActiveGroupCapacityAfterSizeCompletion() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var receipt = runtime.deploy(artifact(aggregatorDefinition(
                    "aggregate-capacity", "GROUPED_BODIES", 2, 5_000, 1, 2))).toCompletableFuture().join();
            String source = CamelRouteCompiler.endpointUri("tenant-a", "aggregate-capacity",
                    receipt.deploymentId(), "in");
            String target = CamelRouteCompiler.endpointUri("tenant-a", "aggregate-capacity",
                    receipt.deploymentId(), "out");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override public void configure() {
                    from(target).routeId("aggregate-capacity-target-" + receipt.deploymentId())
                            .to("mock:aggregate-capacity");
                }
            });
            MockEndpoint output = runtime.camelContext().getEndpoint("mock:aggregate-capacity", MockEndpoint.class);
            output.expectedMessageCount(2);
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBodyAndHeaders(source, "a-1", Map.of("X-Batch-ID", "batch-a"));
                producer.sendBodyAndHeaders(source, "a-2", Map.of("X-Batch-ID", "batch-a"));
                producer.sendBodyAndHeaders(source, "b-1", Map.of("X-Batch-ID", "batch-b"));
                producer.sendBodyAndHeaders(source, "b-2", Map.of("X-Batch-ID", "batch-b"));
                output.assertIsSatisfied();
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void aggregatorSupportsConcatenatedTextAndLatestStrategies() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var concat = runtime.deploy(artifact(aggregatorDefinition(
                    "aggregate-concat", "CONCATENATED_TEXT", 2, 5_000, 2, 4))).toCompletableFuture().join();
            var latest = runtime.deploy(artifact(aggregatorDefinition(
                    "aggregate-latest", "LATEST", 2, 5_000, 2, 4))).toCompletableFuture().join();
            String concatSource = CamelRouteCompiler.endpointUri("tenant-a", "aggregate-concat",
                    concat.deploymentId(), "in");
            String concatTarget = CamelRouteCompiler.endpointUri("tenant-a", "aggregate-concat",
                    concat.deploymentId(), "out");
            String latestSource = CamelRouteCompiler.endpointUri("tenant-a", "aggregate-latest",
                    latest.deploymentId(), "in");
            String latestTarget = CamelRouteCompiler.endpointUri("tenant-a", "aggregate-latest",
                    latest.deploymentId(), "out");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override public void configure() {
                    from(concatTarget).routeId("aggregate-concat-target-" + concat.deploymentId())
                            .to("mock:aggregate-concat");
                    from(latestTarget).routeId("aggregate-latest-target-" + latest.deploymentId())
                            .to("mock:aggregate-latest");
                }
            });
            MockEndpoint concatOutput = runtime.camelContext().getEndpoint("mock:aggregate-concat", MockEndpoint.class);
            MockEndpoint latestOutput = runtime.camelContext().getEndpoint("mock:aggregate-latest", MockEndpoint.class);
            concatOutput.expectedBodiesReceived("AB");
            latestOutput.expectedBodiesReceived("latest");
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBodyAndHeaders(concatSource, "A", Map.of("X-Batch-ID", "concat"));
                producer.sendBodyAndHeaders(concatSource, "B", Map.of("X-Batch-ID", "concat"));
                producer.sendBodyAndHeaders(latestSource, "old", Map.of("X-Batch-ID", "latest"));
                producer.sendBodyAndHeaders(latestSource, "latest", Map.of("X-Batch-ID", "latest"));
                concatOutput.assertIsSatisfied();
                latestOutput.assertIsSatisfied();
            } finally {
                producer.stop();
            }
        }
    }


    @Test
    void aggregatorDoesNotLoseConcurrentUpdatesForTheSameCorrelationKey() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var receipt = runtime.deploy(artifact(aggregatorDefinition(
                    "aggregate-concurrent", "GROUPED_BODIES", 20, 5_000, 2, 25))).toCompletableFuture().join();
            String source = CamelRouteCompiler.endpointUri("tenant-a", "aggregate-concurrent",
                    receipt.deploymentId(), "in");
            String target = CamelRouteCompiler.endpointUri("tenant-a", "aggregate-concurrent",
                    receipt.deploymentId(), "out");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override public void configure() {
                    from(target).routeId("aggregate-concurrent-target-" + receipt.deploymentId())
                            .to("mock:aggregate-concurrent");
                }
            });
            MockEndpoint output = runtime.camelContext().getEndpoint("mock:aggregate-concurrent", MockEndpoint.class);
            output.expectedMessageCount(1);
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            ExecutorService executor = Executors.newFixedThreadPool(8);
            try {
                List<Future<?>> sends = new ArrayList<>();
                for (int i = 0; i < 20; i++) {
                    int index = i;
                    sends.add(executor.submit(() -> producer.sendBodyAndHeaders(
                            source, "item-" + index, Map.of("X-Batch-ID", "shared-batch"))));
                }
                for (Future<?> send : sends) send.get(15, TimeUnit.SECONDS);
                output.assertIsSatisfied();
                Object body = output.getExchanges().getFirst().getMessage().getBody();
                assertTrue(body instanceof List<?>);
                List<?> values = (List<?>) body;
                assertEquals(20, values.size());
                for (int i = 0; i < 20; i++) assertTrue(values.contains("item-" + i));
            } finally {
                executor.shutdownNow();
                producer.stop();
            }
        }
    }

    @Test
    void aggregatorTimeoutEmitsPartialGroupWithCompletionMetadata() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var receipt = runtime.deploy(artifact(aggregatorDefinition(
                    "aggregate-timeout", "GROUPED_BODIES", 0, 1_000, 2, 5))).toCompletableFuture().join();
            String source = CamelRouteCompiler.endpointUri("tenant-a", "aggregate-timeout",
                    receipt.deploymentId(), "in");
            String target = CamelRouteCompiler.endpointUri("tenant-a", "aggregate-timeout",
                    receipt.deploymentId(), "out");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override public void configure() {
                    from(target).routeId("aggregate-timeout-target-" + receipt.deploymentId())
                            .to("mock:aggregate-timeout");
                }
            });
            MockEndpoint output = runtime.camelContext().getEndpoint("mock:aggregate-timeout", MockEndpoint.class);
            output.expectedMessageCount(1);
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBodyAndHeaders(source, "partial", Map.of("X-Batch-ID", "timeout-batch"));
                output.assertIsSatisfied();
                Exchange completed = output.getExchanges().getFirst();
                assertEquals(List.of("partial"), completed.getMessage().getBody());
                assertEquals(1, completed.getMessage().getHeader("Wayang-Aggregation-Size", Integer.class));
                assertEquals("timeout", completed.getMessage().getHeader(
                        "Wayang-Aggregation-Completion-Reason", String.class));
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void aggregatorRejectsMissingKeysAndEnforcesGroupAndMessageBounds() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var receipt = runtime.deploy(artifact(aggregatorDefinition(
                    "aggregate-bounds", "GROUPED_BODIES", 0, 5_000, 1, 2))).toCompletableFuture().join();
            String source = CamelRouteCompiler.endpointUri("tenant-a", "aggregate-bounds",
                    receipt.deploymentId(), "in");
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                Exchange missingKey = producer.send(source, exchange -> exchange.getMessage().setBody("missing"));
                assertTrue(missingKey.isFailed());
                producer.sendBodyAndHeaders(source, "first", Map.of("X-Batch-ID", "group-a"));
                Exchange tooManyGroups = producer.send(source, exchange -> {
                    exchange.getMessage().setHeader("X-Batch-ID", "group-b");
                    exchange.getMessage().setBody("second-group");
                });
                assertTrue(tooManyGroups.isFailed());
                producer.sendBodyAndHeaders(source, "second", Map.of("X-Batch-ID", "group-a"));
                Exchange tooManyMessages = producer.send(source, exchange -> {
                    exchange.getMessage().setHeader("X-Batch-ID", "group-a");
                    exchange.getMessage().setBody("third");
                });
                assertTrue(tooManyMessages.isFailed());
                Exchange unsupportedBody = producer.send(source, exchange -> {
                    exchange.getMessage().setHeader("X-Batch-ID", "group-a");
                    exchange.getMessage().setBody(42);
                });
                assertTrue(unsupportedBody.isFailed());
            } finally {
                producer.stop();
            }
        }
    }



    @Test
    void aggregatorRejectsRouteLevelRetriesWithoutAcknowledgementSemantics() {
        IntegrationDefinition valid = aggregatorDefinition(
                "aggregate-retry", "GROUPED_BODIES", 2, 5_000, 2, 4);
        RouteDefinition route = valid.routes().getFirst();
        ErrorPolicy retryPolicy = new ErrorPolicy(new RetryPolicy(2, 0, 0, 1.0d, false), null, true);
        IntegrationDefinition invalid = new IntegrationDefinition(valid.schemaVersion(), valid.integrationId(),
                valid.version(), valid.endpoints(),
                List.of(new RouteDefinition(route.routeId(), route.sourceEndpointId(), route.startNodeId(),
                        route.nodes(), route.edges(), retryPolicy)));
        assertThrows(IllegalArgumentException.class,
                () -> new CamelRouteCompiler().compile(invalid, "tenant-a", "deployment-a"));
    }

    @Test
    void aggregatorUndeployClearsIncompleteCorrelationGroups() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            IntegrationDefinition definition = aggregatorDefinition(
                    "aggregate-undeploy", "GROUPED_BODIES", 3, 300_000, 1, 5);
            var first = runtime.deploy(artifact(definition)).toCompletableFuture().join();
            String firstSource = CamelRouteCompiler.endpointUri("tenant-a", "aggregate-undeploy",
                    first.deploymentId(), "in");
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBodyAndHeaders(firstSource, "unfinished", Map.of("X-Batch-ID", "old-group"));
                runtime.undeploy(first.deploymentId()).toCompletableFuture().join();

                var second = runtime.deploy(artifact(definition)).toCompletableFuture().join();
                String secondSource = CamelRouteCompiler.endpointUri("tenant-a", "aggregate-undeploy",
                        second.deploymentId(), "in");
                String secondTarget = CamelRouteCompiler.endpointUri("tenant-a", "aggregate-undeploy",
                        second.deploymentId(), "out");
                runtime.camelContext().addRoutes(new RouteBuilder() {
                    @Override public void configure() {
                        from(secondTarget).routeId("aggregate-undeploy-target-" + second.deploymentId())
                                .to("mock:aggregate-undeploy");
                    }
                });
                MockEndpoint output = runtime.camelContext().getEndpoint(
                        "mock:aggregate-undeploy", MockEndpoint.class);
                output.expectedBodiesReceived(List.of("new-1", "new-2", "new-3"));
                producer.sendBodyAndHeaders(secondSource, "new-1", Map.of("X-Batch-ID", "new-group"));
                producer.sendBodyAndHeaders(secondSource, "new-2", Map.of("X-Batch-ID", "new-group"));
                producer.sendBodyAndHeaders(secondSource, "new-3", Map.of("X-Batch-ID", "new-group"));
                output.assertIsSatisfied();
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void splitterProcessesEachBoundedBodyPartAndPreservesDownstreamRouting() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var receipt = runtime.deploy(artifact(splitterDefinition(3))).toCompletableFuture().join();
            String sourceUri = CamelRouteCompiler.endpointUri("tenant-a", "split-orders",
                    receipt.deploymentId(), "in");
            String targetUri = CamelRouteCompiler.endpointUri("tenant-a", "split-orders",
                    receipt.deploymentId(), "out");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(targetUri).routeId("split-target-" + receipt.deploymentId()).to("mock:split-target");
                }
            });

            MockEndpoint target = runtime.camelContext().getEndpoint("mock:split-target", MockEndpoint.class);
            target.expectedBodiesReceived("one", "two", "three");
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                producer.sendBody(sourceUri, List.of("one", "two", "three"));
                target.assertIsSatisfied();
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void streamingSplitterFailsAtThePartLimitWithoutProcessingAnExtraPart() throws Exception {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var receipt = runtime.deploy(artifact(splitterDefinition(2))).toCompletableFuture().join();
            String sourceUri = CamelRouteCompiler.endpointUri("tenant-a", "split-orders",
                    receipt.deploymentId(), "in");
            String targetUri = CamelRouteCompiler.endpointUri("tenant-a", "split-orders",
                    receipt.deploymentId(), "out");
            runtime.camelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(targetUri).routeId("split-limit-target-" + receipt.deploymentId())
                            .to("mock:split-limit-target");
                }
            });

            MockEndpoint target = runtime.camelContext().getEndpoint(
                    "mock:split-limit-target", MockEndpoint.class);
            target.expectedBodiesReceived("one", "two");
            ProducerTemplate producer = runtime.camelContext().createProducerTemplate();
            try {
                Exchange failed = producer.send(sourceUri, exchange ->
                        exchange.getMessage().setBody(List.of("one", "two", "three")));
                assertTrue(failed.isFailed());
                target.assertIsSatisfied();
            } finally {
                producer.stop();
            }
        }
    }


    private static IntegrationDefinition aggregatorDefinition(String integrationId, String strategy,
                                                               int completionSize, long completionTimeoutMillis,
                                                               int maxGroups, int maxMessagesPerGroup) {
        return new IntegrationDefinition(7, integrationId, "1.0.0",
                List.of(
                        new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition(integrationId + "-aggregate-route", "in", "aggregate",
                        List.of(
                                new RouteNode("aggregate", "wayang.aggregator", Map.of(
                                        "correlationHeader", "X-Batch-ID",
                                        "strategy", strategy,
                                        "completionSize", Integer.toString(completionSize),
                                        "completionTimeoutMillis", Long.toString(completionTimeoutMillis),
                                        "maxGroups", Integer.toString(maxGroups),
                                        "maxMessagesPerGroup", Integer.toString(maxMessagesPerGroup)), null),
                                new RouteNode("send", "wayang.send", Map.of(), "out")),
                        List.of(new RouteEdge("aggregate", "send")), defaultPolicy())));
    }

    private static IntegrationDefinition splitterDefinition(int maxParts) {
        return new IntegrationDefinition(7, "split-orders", "1.0.0",
                List.of(
                        new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("split-route", "in", "split",
                        List.of(
                                new RouteNode("split", "wayang.splitter", Map.of(
                                        "expressionKind", "BODY",
                                        "streaming", "true",
                                        "parallelProcessing", "false",
                                        "maxParts", Integer.toString(maxParts)), null),
                                new RouteNode("send", "wayang.send", Map.of(), "out")),
                        List.of(new RouteEdge("split", "send")), defaultPolicy())));
    }

    private static ErrorPolicy defaultPolicy() {
        return new ErrorPolicy(new RetryPolicy(1, 0, 0, 1.0d, false), null, true);
    }

    private static IntegrationArtifact artifact(IntegrationDefinition definition) {
        return artifact(definition, "tenant-a");
    }

    private static IntegrationArtifact artifact(IntegrationDefinition definition, String tenantId) {
        String canonical = CanonicalIntegrationJson.serialize(definition);
        return new IntegrationArtifact(definition.integrationId(), tenantId, definition.version(),
                definition.schemaVersion(), CanonicalIntegrationJson.sha256(canonical), canonical);
    }
}
