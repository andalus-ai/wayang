package tech.kayys.wayang.integration.camel;

import org.junit.jupiter.api.Test;
import tech.kayys.wayang.expression.Scope;
import tech.kayys.wayang.integration.ir.ConditionExpression;
import tech.kayys.wayang.integration.ir.ConditionExpressionKind;
import tech.kayys.wayang.integration.ir.EndpointDefinition;
import tech.kayys.wayang.integration.ir.EndpointRole;
import tech.kayys.wayang.integration.ir.ErrorPolicy;
import tech.kayys.wayang.integration.ir.FileEndpointConfiguration;
import tech.kayys.wayang.integration.ir.IntegrationDefinition;
import tech.kayys.wayang.integration.ir.RetryPolicy;
import tech.kayys.wayang.integration.ir.RouteDefinition;
import tech.kayys.wayang.integration.ir.RouteEdge;
import tech.kayys.wayang.integration.ir.RouteNode;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CamelRouteCompilerTest {

    @Test
    void compilesAndEvaluatesWayangFeelFilterAndTransformExpressions() {
        ErrorPolicy policy = defaultPolicy();
        IntegrationDefinition definition = new IntegrationDefinition(1, "feel-eip", "1",
                List.of(new EndpointDefinition("source", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("target", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("feel-route", "source", "filter",
                        List.of(new RouteNode("filter", "wayang.filter", Map.of("expression", "body.amount > 0"), null),
                                new RouteNode("transform", "wayang.transform", Map.of("expression", "body.amount * body.quantity"), null),
                                new RouteNode("send", "wayang.send", Map.of(), "target")),
                        List.of(new RouteEdge("filter", "transform", null), new RouteEdge("transform", "send", null)), policy)));
        var compiled = new CamelRouteCompiler().compile(definition, "tenant", "deployment").getFirst();
        var filter = compiled.actions().get(0);
        var transform = compiled.actions().get(1);
        assertEquals("expression-filter", filter.kind());
        assertEquals("expression-transform", transform.kind());
        Scope accepted = Scope.of(Map.of("body", Map.of("amount", 12, "quantity", 3), "headers", Map.of("traceId", "trace-1")));
        Scope rejected = Scope.of(Map.of("body", Map.of("amount", -1, "quantity", 3), "headers", Map.of("traceId", "trace-2")));
        Scope missingAmount = Scope.of(Map.of("body", Map.of("quantity", 3), "headers", Map.of()));
        assertTrue(filter.expression().test(accepted));
        assertFalse(filter.expression().test(rejected));
        assertFalse(filter.expression().test(missingAmount), "missing values must not pass a filter");
        assertEquals(new java.math.BigDecimal("36"), transform.expression().evaluate(accepted));
    }

    @Test
    void compilesSchemaV6JsonBodyConditionIntoTypedChoiceBranch() {
        ConditionExpression condition = new ConditionExpression(
                "priority-order", ConditionExpressionKind.BODY_JSON_PATH_EQUALS,
                null, "$.order.priority", Character.toString('"') + "high" + '"');
        RouteDefinition route = new RouteDefinition("orders-route", "source", "router",
                List.of(
                        new RouteNode("router", "wayang.content-based-router", Map.of(), null),
                        new RouteNode("priority-send", "wayang.send", Map.of(), "priority"),
                        new RouteNode("default-send", "wayang.send", Map.of(), "fallback")),
                List.of(
                        new RouteEdge("router", "priority-send", null, "priority-order", false),
                        new RouteEdge("router", "default-send", null, null, true)),
                defaultPolicy());
        IntegrationDefinition definition = new IntegrationDefinition(6, "orders", "6",
                List.of(
                        new EndpointDefinition("source", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("priority", "direct", EndpointRole.PRODUCER, Map.of(), Map.of()),
                        new EndpointDefinition("fallback", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(route), List.of(condition));

        var compiled = new CamelRouteCompiler().compile(definition, "tenant", "deployment");

        assertEquals(ConditionExpressionKind.BODY_JSON_PATH_EQUALS,
                compiled.getFirst().choice().branches().getFirst().kind());
        assertEquals("$.order.priority", compiled.getFirst().choice().branches().getFirst().jsonPath());
        assertEquals(Character.toString('"') + "high" + '"', compiled.getFirst().choice().branches().getFirst().expectedValue());
    }

    @Test
    void compilesCustomEipPatternsThroughTrustedPatternCompiler() {
        CamelEipPatternCompiler provider = new CamelEipPatternCompiler() {
            @Override public String compilerId() { return "test.custom.enrichment"; }
            @Override public String version() { return "1.2.0"; }
            @Override public Set<String> patternIds() { return Set.of("wayang.custom-enrich"); }
            @Override public CompiledRoute compile(CamelEipPatternCompilationContext context) {
                assertEquals("tenant", context.tenantId());
                assertEquals("custom-enrichment", context.integrationId());
                assertEquals("direct", context.endpoints().get("source").componentId());
                return new CompiledRoute(context.routeId(), context.sourceUri(), List.of(),
                        null, null, null, context.route().errorPolicy().retryPolicy(),
                        null, null, List.of(), List.of());
            }
        };
        var patterns = new CamelEipPatternCompilerRegistry(List.of(provider));
        var definition = new IntegrationDefinition(6, "custom-enrichment", "1",
                List.of(new EndpointDefinition("source", "direct", EndpointRole.CONSUMER, Map.of(), Map.of())),
                List.of(new RouteDefinition("custom-route", "source", "enrich",
                        List.of(new RouteNode("enrich", "wayang.custom-enrich", Map.of("mode", "safe"), null)),
                        List.of(), defaultPolicy())));

        var compiled = new CamelRouteCompiler(CamelExtensionRegistry.builtIns(), patterns)
                .compile(definition, "tenant", "deployment").getFirst();

        assertEquals(CamelRouteCompiler.endpointUri("tenant", "custom-enrichment", "deployment", "source"),
                compiled.sourceUri());
        assertEquals("wayang-", compiled.routeId().substring(0, 7));
        assertEquals(Map.of("wayang.custom-enrich", "1.2.0"), patterns.versionsByPatternId());
    }

    @Test
    void patternCompilerRegistryRejectsDuplicateAndBuiltInPatternOwnership() {
        CamelEipPatternCompiler first = patternCompiler("first.custom.compiler", "wayang.custom-step");
        CamelEipPatternCompiler second = patternCompiler("second.custom.compiler", "wayang.custom-step");
        assertThrows(IllegalArgumentException.class,
                () -> new CamelEipPatternCompilerRegistry(List.of(first, second)));
        assertThrows(IllegalArgumentException.class,
                () -> new CamelEipPatternCompilerRegistry(List.of(
                        patternCompiler("override.send.compiler", "wayang.send"))));
    }

    private static CamelEipPatternCompiler patternCompiler(String compilerId, String patternId) {
        return new CamelEipPatternCompiler() {
            @Override public String compilerId() { return compilerId; }
            @Override public String version() { return "1.0.0"; }
            @Override public Set<String> patternIds() { return Set.of(patternId); }
            @Override public CompiledRoute compile(CamelEipPatternCompilationContext context) {
                return new CompiledRoute(context.routeId(), context.sourceUri(), List.of(),
                        null, null, null, context.route().errorPolicy().retryPolicy(),
                        null, null, List.of(), List.of());
            }
        };
    }

    @Test
    void headerPredicateRejectsJsonBodyConditionKinds() {
        assertThrows(IllegalArgumentException.class,
                () -> new HeaderEqualsPredicate(
                        ConditionExpressionKind.BODY_JSON_PATH_EQUALS, "X-Header", "value"));
    }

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


    @Test
    void compilesGovernedFileConsumerToInternalTimerSource() {
        var file = new FileEndpointConfiguration("storage-main", "inbound",
                FileEndpointConfiguration.Operation.READ, "*.csv", 1024, 10, false);
        IntegrationDefinition definition = new IntegrationDefinition(5, "file-import", "1",
                List.of(
                        new EndpointDefinition("files", "file", EndpointRole.CONSUMER, Map.of(), Map.of(),
                                null, null, file, null),
                        new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("file-import-route", "files", "send",
                        List.of(new RouteNode("send", "wayang.send", Map.of(), "out")),
                        List.of(), defaultPolicy())));
        var compiled = new CamelRouteCompiler().compile(definition, "tenant", "deployment").getFirst();
        assertEquals(file, compiled.fileSource());
        assertTrue(compiled.sourceUri().startsWith("timer:wayang-file-"));
        assertEquals(1000, Long.parseLong(compiled.sourceUri().substring(compiled.sourceUri().indexOf("period=") + 7)));
    }

    @Test
    void compilesGovernedFileProducerAsAnInternalDirectConsumer() {
        var file = new FileEndpointConfiguration("storage-main", "outbound",
                FileEndpointConfiguration.Operation.WRITE, "*.json", 1024, 10, false);
        IntegrationDefinition definition = new IntegrationDefinition(5, "file-export", "1",
                List.of(
                        new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("files", "file", EndpointRole.PRODUCER, Map.of(), Map.of(),
                                null, null, file, null)),
                List.of(new RouteDefinition("file-export-route", "in", "send",
                        List.of(new RouteNode("send", "wayang.send", Map.of(), "files")),
                        List.of(), defaultPolicy())));
        var compiled = new CamelRouteCompiler().compile(definition, "tenant", "deployment").getFirst();
        assertEquals(1, compiled.fileTargets().size());
        assertEquals(file, compiled.fileTargets().getFirst().configuration());
        assertTrue(compiled.targetUris().getFirst().startsWith("direct:wayang-"));
    }

    @Test
    void rejectsFileConsumerConfigurationsAboveMemoryBackedLimit() {
        var file = new FileEndpointConfiguration("storage-main", "",
                FileEndpointConfiguration.Operation.READ, "*.csv", 32L * 1024 * 1024, 10, false);
        IntegrationDefinition definition = new IntegrationDefinition(5, "large-file-import", "1",
                List.of(
                        new EndpointDefinition("files", "file", EndpointRole.CONSUMER, Map.of(), Map.of(),
                                null, null, file, null),
                        new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("large-file-route", "files", "send",
                        List.of(new RouteNode("send", "wayang.send", Map.of(), "out")),
                        List.of(), defaultPolicy())));
        assertThrows(IllegalArgumentException.class,
                () -> new CamelRouteCompiler().compile(definition, "tenant", "deployment"));
    }

    @Test
    void rejectsFileConsumersAsRoutingSlipDynamicRouterAndFanOutSources() {
        var file = new FileEndpointConfiguration("storage-main", "",
                FileEndpointConfiguration.Operation.READ, "*.csv", 1024, 10, false);
        var source = new EndpointDefinition("files", "file", EndpointRole.CONSUMER,
                Map.of(), Map.of(), null, null, file, null);
        var first = new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of());
        var second = new EndpointDefinition("out-2", "direct", EndpointRole.PRODUCER, Map.of(), Map.of());

        IntegrationDefinition routingSlip = new IntegrationDefinition(5, "file-slip", "1",
                List.of(source, first),
                List.of(new RouteDefinition("route", "files", "slip",
                        List.of(new RouteNode("slip", "wayang.routing-slip",
                                Map.of("endpointIds", "out"), null)),
                        List.of(), defaultPolicy())));
        IntegrationDefinition dynamicRouter = new IntegrationDefinition(5, "file-dynamic", "1",
                List.of(source, first),
                List.of(new RouteDefinition("route", "files", "dynamic",
                        List.of(new RouteNode("dynamic", "wayang.dynamic-router",
                                Map.of("destinationHeader", "X-Next", "allowedEndpointIds", "out", "maxHops", "2"), null)),
                        List.of(), defaultPolicy())));
        IntegrationDefinition multicast = new IntegrationDefinition(5, "file-multicast", "1",
                List.of(source, first, second),
                List.of(new RouteDefinition("route", "files", "fan-out",
                        List.of(new RouteNode("fan-out", "wayang.multicast", Map.of(), null),
                                new RouteNode("send-a", "wayang.send", Map.of(), "out"),
                                new RouteNode("send-b", "wayang.send", Map.of(), "out-2")),
                        List.of(new RouteEdge("fan-out", "send-a", null),
                                new RouteEdge("fan-out", "send-b", null)), defaultPolicy())));

        CamelRouteCompiler compiler = new CamelRouteCompiler();
        assertThrows(IllegalArgumentException.class, () -> compiler.compile(routingSlip, "tenant", "deployment"));
        assertThrows(IllegalArgumentException.class, () -> compiler.compile(dynamicRouter, "tenant", "deployment"));
        assertThrows(IllegalArgumentException.class, () -> compiler.compile(multicast, "tenant", "deployment"));
    }

    @Test
    void compilesFileProducerAsAFanOutDestination() {
        var file = new FileEndpointConfiguration("storage-main", "outbound",
                FileEndpointConfiguration.Operation.WRITE, "*.json", 1024, 10, false);
        IntegrationDefinition definition = new IntegrationDefinition(5, "file-fan-out", "1",
                List.of(
                        new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("files", "file", EndpointRole.PRODUCER, Map.of(), Map.of(),
                                null, null, file, null),
                        new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("file-fan-out-route", "in", "fan-out",
                        List.of(new RouteNode("fan-out", "wayang.multicast", Map.of(), null),
                                new RouteNode("file-send", "wayang.send", Map.of(), "files"),
                                new RouteNode("direct-send", "wayang.send", Map.of(), "out")),
                        List.of(new RouteEdge("fan-out", "file-send", null),
                                new RouteEdge("fan-out", "direct-send", null)), defaultPolicy())));

        var compiled = new CamelRouteCompiler().compile(definition, "tenant", "deployment").getFirst();

        assertEquals(1, compiled.fileTargets().size());
        assertEquals(file, compiled.fileTargets().getFirst().configuration());
        assertEquals(2, compiled.fanOut().targetUris().size());
    }

    @Test
    void rejectsFileProducerAsRoutingSlipOrDynamicRouterDestination() {
        var file = new FileEndpointConfiguration("storage-main", "outbound",
                FileEndpointConfiguration.Operation.WRITE, "*.json", 1024, 10, false);
        var source = new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of());
        var target = new EndpointDefinition("files", "file", EndpointRole.PRODUCER,
                Map.of(), Map.of(), null, null, file, null);
        IntegrationDefinition routingSlip = new IntegrationDefinition(5, "file-slip-target", "1",
                List.of(source, target),
                List.of(new RouteDefinition("route", "in", "slip",
                        List.of(new RouteNode("slip", "wayang.routing-slip",
                                Map.of("endpointIds", "files"), null)),
                        List.of(), defaultPolicy())));
        IntegrationDefinition dynamicRouter = new IntegrationDefinition(5, "file-dynamic-target", "1",
                List.of(source, target),
                List.of(new RouteDefinition("route", "in", "dynamic",
                        List.of(new RouteNode("dynamic", "wayang.dynamic-router",
                                Map.of("destinationHeader", "X-Next", "allowedEndpointIds", "files", "maxHops", "2"), null)),
                        List.of(), defaultPolicy())));

        CamelRouteCompiler compiler = new CamelRouteCompiler();
        assertThrows(IllegalArgumentException.class, () -> compiler.compile(routingSlip, "tenant", "deployment"));
        assertThrows(IllegalArgumentException.class, () -> compiler.compile(dynamicRouter, "tenant", "deployment"));
    }

    @Test
    void compilesCustomEndpointsThroughTrustedExecutableProviders() {
        CamelEndpointAdapterProvider provider = new CamelEndpointAdapterProvider() {
            @Override public String providerId() { return "test.seda.provider"; }
            @Override public String version() { return "1.0.0"; }
            @Override public String componentId() { return "seda"; }
            @Override public Set<EndpointRole> supportedRoles() {
                return Set.of(EndpointRole.CONSUMER, EndpointRole.PRODUCER);
            }
            @Override public void validateEndpoint(EndpointDefinition endpoint, EndpointRole role,
                    EndpointAddressContext context) {}
            @Override public String createEndpointUri(EndpointDefinition endpoint, EndpointRole role,
                    EndpointAddressContext context) {
                assertEquals(endpoint.endpointId(), context.endpointId());
                assertEquals("tenant", context.tenantId());
                return "seda:" + endpoint.properties().get("queue");
            }
        };
        CamelRuntimeExtension builtIns = new CamelRuntimeExtension() {
            @Override public String extensionId() { return "wayang.camel.built-in"; }
            @Override public String version() { return "1"; }
            @Override public Set<String> endpointComponents() { return Set.of("direct", "file"); }
            @Override public Set<String> eipPatterns() {
                return Set.of("wayang.send", "wayang.content-based-router", "wayang.transform",
                        "wayang.json-transform", "wayang.filter", "wayang.multicast",
                        "wayang.recipient-list", "wayang.routing-slip", "wayang.dynamic-router");
            }
        };
        var registry = new CamelExtensionRegistry(List.of(builtIns), List.of(provider));
        assertEquals(Map.of("seda", "1.0.0"), registry.endpointProviderVersions());
        var definition = new IntegrationDefinition(5, "custom-seda", "1",
                List.of(
                        new EndpointDefinition("in", "seda", EndpointRole.CONSUMER,
                                Map.of("queue", "input"), Map.of()),
                        new EndpointDefinition("out", "seda", EndpointRole.PRODUCER,
                                Map.of("queue", "output"), Map.of())),
                List.of(new RouteDefinition("route", "in", "send",
                        List.of(new RouteNode("send", "wayang.send", Map.of(), "out")),
                        List.of(), defaultPolicy())));

        var compiled = new CamelRouteCompiler(registry).compile(definition, "tenant", "deployment").getFirst();

        assertEquals("seda:input", compiled.sourceUri());
        assertEquals(List.of("seda:output"), compiled.targetUris());
    }

    @Test
    void endpointProviderRegistryRejectsDuplicateComponentOwnership() {
        CamelEndpointAdapterProvider first = endpointProvider("first.seda.provider", "seda");
        CamelEndpointAdapterProvider second = endpointProvider("second.seda.provider", "seda");

        assertThrows(IllegalArgumentException.class,
                () -> CamelExtensionRegistry.withProviders(List.of(first, second)));
    }

    private static CamelEndpointAdapterProvider endpointProvider(String providerId, String componentId) {
        return new CamelEndpointAdapterProvider() {
            @Override public String providerId() { return providerId; }
            @Override public String version() { return "1.0.0"; }
            @Override public String componentId() { return componentId; }
            @Override public Set<EndpointRole> supportedRoles() { return Set.of(EndpointRole.CONSUMER); }
            @Override public void validateEndpoint(EndpointDefinition endpoint, EndpointRole role,
                    EndpointAddressContext context) {}
            @Override public String createEndpointUri(EndpointDefinition endpoint, EndpointRole role,
                    EndpointAddressContext context) {
                return componentId + ":" + endpoint.endpointId();
            }
        };
    }

    @Test
    void endpointProviderRegistryRejectsRoleMismatchAndUnsafeUris() {
        CamelEndpointAdapterProvider provider = new CamelEndpointAdapterProvider() {
            @Override public String providerId() { return "test.seda.security"; }
            @Override public String version() { return "1.0.0"; }
            @Override public String componentId() { return "seda"; }
            @Override public Set<EndpointRole> supportedRoles() { return Set.of(EndpointRole.CONSUMER); }
            @Override public void validateEndpoint(EndpointDefinition endpoint, EndpointRole role,
                    EndpointAddressContext context) {}
            @Override public String createEndpointUri(EndpointDefinition endpoint, EndpointRole role,
                    EndpointAddressContext context) {
                return "seda:input";
            }
        };
        var registry = CamelExtensionRegistry.withProviders(List.of(provider));
        var endpoint = new EndpointDefinition("in", "seda", EndpointRole.CONSUMER, Map.of(), Map.of());
        var context = new CamelEndpointAdapterProvider.EndpointAddressContext(
                "tenant", "integration", "deployment", "in");

        assertThrows(IllegalArgumentException.class,
                () -> registry.endpointUri(endpoint, EndpointRole.PRODUCER, context));

        CamelEndpointAdapterProvider spoofingProvider = new CamelEndpointAdapterProvider() {
            @Override public String providerId() { return "test.seda.spoof"; }
            @Override public String version() { return "1.0.0"; }
            @Override public String componentId() { return "seda"; }
            @Override public Set<EndpointRole> supportedRoles() { return Set.of(EndpointRole.CONSUMER); }
            @Override public void validateEndpoint(EndpointDefinition endpoint, EndpointRole role,
                    EndpointAddressContext context) {}
            @Override public String createEndpointUri(EndpointDefinition ignored, EndpointRole role,
                    EndpointAddressContext ignoredContext) {
                return "direct:outside-component";
            }
        };
        var spoofingRegistry = CamelExtensionRegistry.withProviders(List.of(spoofingProvider));
        assertThrows(IllegalArgumentException.class,
                () -> spoofingRegistry.endpointUri(endpoint, EndpointRole.CONSUMER, context));

        CamelEndpointAdapterProvider credentialProvider = new CamelEndpointAdapterProvider() {
            @Override public String providerId() { return "test.seda.credentials"; }
            @Override public String version() { return "1.0.0"; }
            @Override public String componentId() { return "seda"; }
            @Override public Set<EndpointRole> supportedRoles() { return Set.of(EndpointRole.CONSUMER); }
            @Override public void validateEndpoint(EndpointDefinition endpoint, EndpointRole role,
                    EndpointAddressContext context) {}
            @Override public String createEndpointUri(EndpointDefinition ignored, EndpointRole role,
                    EndpointAddressContext ignoredContext) {
                return "seda://user:secret@broker.example/input";
            }
        };
        var credentialRegistry = CamelExtensionRegistry.withProviders(List.of(credentialProvider));
        assertThrows(IllegalArgumentException.class,
                () -> credentialRegistry.endpointUri(endpoint, EndpointRole.CONSUMER, context));

        CamelEndpointAdapterProvider queryCredentialProvider = new CamelEndpointAdapterProvider() {
            @Override public String providerId() { return "test.seda.query-credentials"; }
            @Override public String version() { return "1.0.0"; }
            @Override public String componentId() { return "seda"; }
            @Override public Set<EndpointRole> supportedRoles() { return Set.of(EndpointRole.CONSUMER); }
            @Override public void validateEndpoint(EndpointDefinition endpoint, EndpointRole role,
                    EndpointAddressContext context) {}
            @Override public String createEndpointUri(EndpointDefinition ignored, EndpointRole role,
                    EndpointAddressContext ignoredContext) {
                return "seda:input?%70assword=secret";
            }
        };
        var queryCredentialRegistry = CamelExtensionRegistry.withProviders(List.of(queryCredentialProvider));
        assertThrows(IllegalArgumentException.class,
                () -> queryCredentialRegistry.endpointUri(endpoint, EndpointRole.CONSUMER, context));
    }

    private static ErrorPolicy defaultPolicy() {
        return new ErrorPolicy(new RetryPolicy(1, 0, 0, 1.0d, false), null, true);
    }
}