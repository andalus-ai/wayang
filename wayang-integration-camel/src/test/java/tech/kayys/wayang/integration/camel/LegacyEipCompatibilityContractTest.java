package tech.kayys.wayang.integration.camel;

import org.junit.jupiter.api.Test;
import tech.kayys.wayang.eip.EipLoader;
import tech.kayys.wayang.eip.IdempotencyStore;
import tech.kayys.wayang.eip.Message;
import tech.kayys.wayang.expression.Scope;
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

/**
 * Compatibility guard: the legacy pipeline remains executable while the Camel adapter
 * explicitly rejects legacy patterns until an individually tested IR mapping exists.
 */
class LegacyEipCompatibilityContractTest {
    @Test
    void legacyPipelineRemainsTheBehavioralOracleForExistingEipTaskDefinitions() {
        var pipeline = EipLoader.load(
                Map.of("steps", List.of(
                        Map.of("type", "filter", "when", "body.amount > 0"),
                        Map.of("type", "map", "mapping", Map.of(
                                "orderId", "body.id",
                                "total", "body.amount * body.quantity")))),
                new IdempotencyStore.InMemory(100));

        var accepted = pipeline.run(
                Message.of(Map.of("id", "order-7", "amount", 12, "quantity", 3)),
                Scope.empty());
        var rejected = pipeline.run(
                Message.of(Map.of("id", "order-8", "amount", -1, "quantity", 3)),
                Scope.empty());

        assertEquals(1, accepted.size());
        Map<?, ?> result = (Map<?, ?>) accepted.getFirst().body();
        assertEquals("order-7", result.get("orderId"));
        assertEquals(0, new java.math.BigDecimal("36").compareTo((java.math.BigDecimal) result.get("total")));
        assertTrue(rejected.isEmpty(), "legacy filter drop semantics must remain unchanged");
    }

    @Test
    void legacyPatternIdsFailClosedInCamelUntilAnExplicitMappingIsImplemented() {
        List<String> legacyPatterns = List.of(
                "wayang.filter", "wayang.transform", "wayang.map", "wayang.parse", "wayang.serialize",
                "wayang.splitter", "wayang.router", "wayang.recipient-list", "wayang.choice",
                "wayang.multicast", "wayang.aggregate", "wayang.resequence", "wayang.idempotent",
                "wayang.validate", "wayang.content-filter", "wayang.envelope", "wayang.claim-check",
                "wayang.loop", "wayang.routing-slip", "wayang.switch", "wayang.load-balance",
                "wayang.retry", "wayang.circuit-breaker", "wayang.throttle", "wayang.delay",
                "wayang.batch", "wayang.correlate", "wayang.label", "wayang.lookup", "wayang.tokenize",
                "wayang.collect");

        for (String patternId : legacyPatterns) {
            try (CamelCoreIntegrationRuntime runtime =
                         new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
                IntegrationDefinition definition = new IntegrationDefinition(1, "legacy-compat", "1.0.0",
                        List.of(
                                new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                                new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                        List.of(new RouteDefinition("legacy-route", "in", "legacy-node",
                                List.of(new RouteNode("legacy-node", patternId, Map.of(), "out")),
                                List.of(), new ErrorPolicy(
                                        new RetryPolicy(1, 0, 0, 1.0d, false), null, true))));
                String canonical = CanonicalIntegrationJson.serialize(definition);
                IntegrationArtifact artifact = new IntegrationArtifact("legacy-compat", "tenant-a", "1.0.0",
                        1, CanonicalIntegrationJson.sha256(canonical), canonical);

                CompletionException failure = assertThrows(CompletionException.class,
                        () -> runtime.deploy(artifact).toCompletableFuture().join(), patternId);
                String message = failure.getCause().getMessage().toLowerCase(java.util.Locale.ROOT);
                assertTrue(message.contains("unsupported_pattern") || message.contains("unsupported eip pattern"),
                        () -> patternId + " must fail with an explicit unsupported-pattern diagnostic: " + message);
                assertTrue(runtime.camelContext().getRoutes().isEmpty(),
                        () -> patternId + " must be rejected before route installation");
            }
        }
    }
}
