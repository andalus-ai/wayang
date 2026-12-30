package tech.kayys.wayang.integration.camel;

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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Documents the current fail-closed boundary for Integration IR error policies.
 *
 * <p>This slice supports bounded attempts and bounded synchronous exponential
 * backoff for explicitly classified transient failures. Jitter, dead-letter
 * routing, cancellation guarantees, and legacy EIP parity remain unsupported.</p>
 */
class CamelRetryPolicyContractTest {

    private static final String UNSUPPORTED_POLICY_MESSAGE =
            "Only transient retries up to 10 total attempts";

    private record PolicyCase(String integrationId, ErrorPolicy policy) {
    }

    @Test
    void acceptsBoundedAttemptCountAndRejectsUnsupportedRetryFeatures() {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var receipt = runtime.deploy(artifact(definition("retry-attempts",
                    new ErrorPolicy(new RetryPolicy(3, 0, 0, 1.0d, false), null, true))))
                    .toCompletableFuture().join();
            assertTrue(runtime.status(receipt.deploymentId()).isPresent());
            assertTrue(runtime.camelContext().getRoutes().size() == 1);

            var delayedReceipt = runtime.deploy(artifact(definition("retry-bounded-backoff",
                    new ErrorPolicy(new RetryPolicy(3, 100, 500, 2.0d, false), null, true))))
                    .toCompletableFuture().join();
            assertTrue(runtime.status(delayedReceipt.deploymentId()).isPresent());
            assertTrue(runtime.camelContext().getRoutes().size() == 2);
        }

        List<PolicyCase> cases = List.of(
                new PolicyCase("retry-attempt-limit",
                        new ErrorPolicy(new RetryPolicy(11, 0, 0, 1.0d, false), null, true)),
                new PolicyCase("retry-delay-over-limit",
                        new ErrorPolicy(new RetryPolicy(2, 100, 60_001, 2.0d, false), null, true)),
                new PolicyCase("retry-delay-missing-initial",
                        new ErrorPolicy(new RetryPolicy(2, 0, 100, 2.0d, false), null, true)),
                new PolicyCase("retry-multiplier-without-delay",
                        new ErrorPolicy(new RetryPolicy(2, 0, 0, 2.0d, false), null, true)),
                new PolicyCase("retry-multiplier-over-limit",
                        new ErrorPolicy(new RetryPolicy(2, 100, 500, 10.1d, false), null, true)),
                new PolicyCase("retry-jitter",
                        new ErrorPolicy(new RetryPolicy(2, 0, 0, 1.0d, true), null, true)),
                new PolicyCase("dead-letter",
                        new ErrorPolicy(new RetryPolicy(1, 0, 0, 1.0d, false), "dead-letter", true)),
                new PolicyCase("permanent-failure-policy",
                        new ErrorPolicy(new RetryPolicy(1, 0, 0, 1.0d, false), null, false)));

        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            for (PolicyCase policyCase : cases) {
                CompletionException failure = assertThrows(CompletionException.class,
                        () -> runtime.deploy(artifact(definition(policyCase.integrationId(), policyCase.policy())))
                                .toCompletableFuture().join(),
                        "policy must be rejected: " + policyCase.integrationId());

                assertTrue(failure.getCause().getMessage().contains(UNSUPPORTED_POLICY_MESSAGE),
                        "unexpected rejection for " + policyCase.integrationId() + ": "
                                + failure.getCause().getMessage());
                assertTrue(runtime.camelContext().getRoutes().isEmpty(),
                        "rejected policy must not install Camel routes: " + policyCase.integrationId());
            }
        }
    }

    private static IntegrationDefinition definition(String integrationId, ErrorPolicy policy) {
        List<EndpointDefinition> endpoints = new ArrayList<>(List.of(
                new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())));
        if (policy.deadLetterEndpointId() != null) {
            endpoints.add(new EndpointDefinition(
                    policy.deadLetterEndpointId(), "direct", EndpointRole.PRODUCER, Map.of(), Map.of()));
        }
        return new IntegrationDefinition(1, integrationId, "1.0.0", endpoints,
                List.of(new RouteDefinition(integrationId + "-route", "in", "send",
                        List.of(new RouteNode("send", "wayang.send", Map.of(), "out")),
                        List.of(), policy)));
    }

    private static IntegrationArtifact artifact(IntegrationDefinition definition) {
        String canonical = CanonicalIntegrationJson.serialize(definition);
        return new IntegrationArtifact(definition.integrationId(), "tenant-retry-contract",
                definition.version(), definition.schemaVersion(),
                CanonicalIntegrationJson.sha256(canonical), canonical);
    }
}
