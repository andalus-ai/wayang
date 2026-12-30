package tech.kayys.wayang.integration.ir;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class KafkaEndpointConfigurationTest {
    @Test
    void acceptsProducerAndConsumerSettingsWithoutBrokerOrCredentialFields() {
        KafkaEndpointConfiguration producer = configuration(null, null);
        KafkaEndpointConfiguration consumer = configuration("orders-workers", KafkaOffsetReset.EARLIEST);

        assertDoesNotThrow(() -> producer.validateForRole(EndpointRole.PRODUCER));
        assertDoesNotThrow(() -> consumer.validateForRole(EndpointRole.CONSUMER));
    }

    @Test
    void rejectsConsumerSettingsOnProducerAndMissingConsumerSettings() {
        assertThrows(IllegalArgumentException.class,
                () -> configuration("workers", KafkaOffsetReset.LATEST).validateForRole(EndpointRole.PRODUCER));
        assertThrows(IllegalArgumentException.class,
                () -> configuration(null, null).validateForRole(EndpointRole.CONSUMER));
    }

    @Test
    void rejectsBidirectionalRoleAndInvalidResourceBounds() {
        assertThrows(IllegalArgumentException.class,
                () -> configuration(null, null).validateForRole(EndpointRole.BIDIRECTIONAL));
        assertThrows(IllegalArgumentException.class, () -> new KafkaEndpointConfiguration(
                "cluster", "orders", null, null, KafkaPayloadEncoding.UTF8, KafkaPayloadEncoding.UTF8,
                1_001, 30_000, 1_024));
        assertThrows(IllegalArgumentException.class, () -> new KafkaEndpointConfiguration(
                "cluster", "orders", null, null, KafkaPayloadEncoding.UTF8, KafkaPayloadEncoding.UTF8,
                10, 300_001, 1_024));
        assertThrows(IllegalArgumentException.class, () -> new KafkaEndpointConfiguration(
                "cluster", "orders", null, null, KafkaPayloadEncoding.UTF8, KafkaPayloadEncoding.UTF8,
                10, 30_000, 10_485_761));
    }

    @Test
    void rejectsUnsafePolicyTopicAndConsumerGroupIdentifiers() {
        assertThrows(IllegalArgumentException.class, () -> new KafkaEndpointConfiguration(
                "https://broker.example", "orders", null, null, KafkaPayloadEncoding.UTF8,
                KafkaPayloadEncoding.UTF8, 10, 30_000, 1_024));
        assertThrows(IllegalArgumentException.class, () -> new KafkaEndpointConfiguration(
                "cluster", "../orders", null, null, KafkaPayloadEncoding.UTF8,
                KafkaPayloadEncoding.UTF8, 10, 30_000, 1_024));
        assertThrows(IllegalArgumentException.class, () -> new KafkaEndpointConfiguration(
                "cluster", "orders", "group with spaces", KafkaOffsetReset.LATEST,
                KafkaPayloadEncoding.UTF8, KafkaPayloadEncoding.UTF8, 10, 30_000, 1_024));
    }

    private static KafkaEndpointConfiguration configuration(String group, KafkaOffsetReset reset) {
        return new KafkaEndpointConfiguration("approved-cluster", "orders.created", group, reset,
                KafkaPayloadEncoding.UTF8, KafkaPayloadEncoding.BASE64, 100, 30_000, 1_048_576);
    }
}
