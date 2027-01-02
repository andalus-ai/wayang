package tech.kayys.wayang.integration.spi.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class KafkaClusterPolicyContractTest {

    @Test
    void validatesProducerAndConsumerRequests() {
        assertEquals(KafkaOperation.PRODUCE, producerRequest().operation());
        assertEquals("orders-workers", consumerRequest().consumerGroup());
    }

    @Test
    void rejectsInvalidOperationFieldsAndUnboundedRequests() {
        assertThrows(IllegalArgumentException.class, () -> new KafkaClusterPolicyRequest(
                "prod", "orders", KafkaOperation.PRODUCE, "group",
                10, 30_000, 1024));
        assertThrows(IllegalArgumentException.class, () -> new KafkaClusterPolicyRequest(
                "prod", "orders", KafkaOperation.CONSUME, null,
                10, 30_000, 1024));
        assertThrows(IllegalArgumentException.class, () -> new KafkaClusterPolicyRequest(
                "prod", "../orders", KafkaOperation.PRODUCE, null,
                10, 30_000, 1024));
        assertThrows(IllegalArgumentException.class, () -> new KafkaClusterPolicyRequest(
                "prod", "orders", KafkaOperation.CONSUME, "group",
                1001, 30_000, 1024));
    }

    @Test
    void resolvedPolicySnapshotsBrokersAndRejectsUnsafeConnectionValues() {
        var brokers = new ArrayList<>(List.of("kafka-a.internal:9093", "[2001:db8::1]:9093"));
        var policy = policy(brokers);
        brokers.add("attacker.example:9092");

        assertEquals(2, policy.bootstrapServers().size());
        assertTrue(policy.isScopedTo(consumerRequest()));
        assertFalse(policy.isScopedTo(producerRequest()));
        assertFalse(policy.isScopedTo(new KafkaClusterPolicyRequest("prod", "orders.created",
                KafkaOperation.CONSUME, "orders-workers", 50, 30_000, 1_048_576)));

        assertThrows(UnsupportedOperationException.class,
                () -> policy.bootstrapServers().add("other.internal:9093"));
        assertThrows(IllegalArgumentException.class, () -> policy(List.of("https://broker:9093")));
        assertThrows(IllegalArgumentException.class, () -> policy(List.of("broker:99999")));
    }

    @Test
    void enforcesCredentialReferenceOnlyForSaslModes() {
        assertThrows(IllegalArgumentException.class, () -> new KafkaClusterPolicy(
                "prod", "orders", KafkaOperation.PRODUCE, null, List.of("broker:9093"),
                KafkaAuthentication.SASL_SCRAM_SHA_512, null, 4, 10_000, 1, 10, 30_000, 1024));
        assertThrows(IllegalArgumentException.class, () -> new KafkaClusterPolicy(
                "prod", "orders", KafkaOperation.PRODUCE, null, List.of("broker:9093"),
                KafkaAuthentication.TLS, new KafkaCredentialReference("vault", "kafka/prod"), 4, 10_000, 1, 10, 30_000, 1024));
        assertThrows(IllegalArgumentException.class, () ->
                new KafkaCredentialReference("vault", "password with spaces"));
        assertEquals(KafkaAuthentication.SASL_SCRAM_SHA_512, new KafkaClusterPolicy(
                "prod", "orders", KafkaOperation.PRODUCE, null, List.of("broker:9093"),
                KafkaAuthentication.SASL_SCRAM_SHA_512, new KafkaCredentialReference("vault", "kafka/prod"),
                4, 10_000, 1, 10, 30_000, 1024).authentication());
    }

    @Test
    void resolverReceivesAuthenticatedContextAndOperationScopedRequest() {
        AuthenticatedTenantContext tenant = () -> "tenant-a";
        KafkaClusterPolicyRequest request = consumerRequest();
        KafkaClusterPolicyResolver resolver = (context, resolvedRequest) -> {
            assertEquals("tenant-a", context.tenantId());
            assertEquals(request, resolvedRequest);
            return CompletableFuture.completedFuture(Optional.empty());
        };

        assertFalse(resolver.resolve(tenant, request).toCompletableFuture().join().isPresent());
    }

    private static KafkaClusterPolicyRequest producerRequest() {
        return new KafkaClusterPolicyRequest("prod", "orders.created", KafkaOperation.PRODUCE,
                null, 100, 30_000, 1_048_576);
    }

    private static KafkaClusterPolicyRequest consumerRequest() {
        return new KafkaClusterPolicyRequest("prod", "orders.created", KafkaOperation.CONSUME,
                "orders-workers", 100, 30_000, 1_048_576);
    }

    private static KafkaClusterPolicy policy(List<String> brokers) {
        return new KafkaClusterPolicy("prod", "orders.created", KafkaOperation.CONSUME,
                "orders-workers", brokers, KafkaAuthentication.TLS, null,
                4, 10_000, 1, 100, 30_000, 1_048_576);
    }
}
