package tech.kayys.wayang.integration.ir;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MessagingEndpointConfigurationTest {
    @Test
    void validatesJmsQueueConsumerAndRejectsConsumerOnlyOptionsOnProducer() {
        var consumer = new JmsEndpointConfiguration("broker-east", "orders.in",
                JmsDestinationType.QUEUE, JmsDeliveryMode.PERSISTENT,
                JmsAcknowledgementMode.CLIENT, null, true, 4, 30_000);
        assertDoesNotThrow(() -> consumer.validateForRole(EndpointRole.CONSUMER));

        var producer = new JmsEndpointConfiguration("broker-east", "orders.out",
                JmsDestinationType.QUEUE, JmsDeliveryMode.PERSISTENT,
                JmsAcknowledgementMode.AUTO, null, false, 1, 30_000);
        assertDoesNotThrow(() -> producer.validateForRole(EndpointRole.PRODUCER));
        assertThrows(IllegalArgumentException.class, () -> consumer.validateForRole(EndpointRole.PRODUCER));
    }

    @Test
    void validatesAmqp10ConsumerSettlementContract() {
        var consumer = new AmqpEndpointConfiguration("amqp-prod", "orders/events",
                AmqpDeliveryMode.AT_LEAST_ONCE, AmqpSettlementMode.UNSETTLED,
                true, 250, 30_000);
        assertDoesNotThrow(() -> consumer.validateForRole(EndpointRole.CONSUMER));
        assertThrows(IllegalArgumentException.class, () -> consumer.validateForRole(EndpointRole.PRODUCER));
    }

    @Test
    void schemaV5RequiresTypedConfigurationAndRejectsGenericBrokerOptions() {
        var catalog = new StaticComponentCatalog(Set.of("jms", "amqp"), Set.of());
        var validator = new IntegrationDefinitionValidator(catalog);
        var policy = new ErrorPolicy(new RetryPolicy(1, 0, 0, 1.0d, false), null, true);
        var route = new RouteDefinition("r", "in", "start",
                java.util.List.of(new RouteNode("start", "noop", Map.of(), null)), java.util.List.of(), policy);

        var missing = new IntegrationDefinition(5, "orders", "1.0.0",
                java.util.List.of(new EndpointDefinition("in", "jms", EndpointRole.CONSUMER, Map.of(), Map.of())),
                java.util.List.of(route));
        assertTrue(validator.validate(missing).errors().stream()
                .anyMatch(issue -> issue.code().equals("WIR_JMS_CONFIGURATION_REQUIRED")));

        var unsafe = new IntegrationDefinition(5, "orders", "1.0.0",
                java.util.List.of(new EndpointDefinition("in", "amqp", EndpointRole.CONSUMER,
                        Map.of("brokerUrl", "amqp://untrusted"), Map.of(), null, null, null,
                        new AmqpEndpointConfiguration("broker", "orders", AmqpDeliveryMode.AT_LEAST_ONCE,
                                AmqpSettlementMode.UNSETTLED, false, 10, 5_000))),
                java.util.List.of(route));
        assertTrue(validator.validate(unsafe).errors().stream()
                .anyMatch(issue -> issue.code().equals("WIR_AMQP_GENERIC_PROPERTIES")));
    }

    @Test
    void rejectsTypedMessagingConfigurationOnWrongComponentAndOldSchema() {
        var catalog = new StaticComponentCatalog(Set.of("direct"), Set.of());
        var validator = new IntegrationDefinitionValidator(catalog);
        var config = new JmsEndpointConfiguration("broker", "orders",
                JmsDestinationType.QUEUE, JmsDeliveryMode.PERSISTENT,
                JmsAcknowledgementMode.AUTO, null, false, 1, 5_000);
        var endpoint = new EndpointDefinition("in", "direct", EndpointRole.CONSUMER,
                Map.of(), Map.of(), null, null, config, null);
        var definition = new IntegrationDefinition(4, "orders", "1.0.0",
                java.util.List.of(endpoint), java.util.List.of());
        assertTrue(validator.validate(definition).errors().stream()
                .anyMatch(issue -> issue.code().equals("WIR_MESSAGING_SCHEMA_VERSION")));
        assertTrue(validator.validate(new IntegrationDefinition(5, "orders", "1.0.0",
                java.util.List.of(endpoint), java.util.List.of())).errors().stream()
                .anyMatch(issue -> issue.code().equals("WIR_JMS_CONFIGURATION_COMPONENT")));
    }

    @Test
    void boundsDestinationAndConcurrencyInputs() {
        assertThrows(IllegalArgumentException.class, () -> new JmsEndpointConfiguration(
                "broker", "../admin", JmsDestinationType.QUEUE, JmsDeliveryMode.PERSISTENT,
                JmsAcknowledgementMode.AUTO, null, false, 1, 5_000));
        assertThrows(IllegalArgumentException.class, () -> new AmqpEndpointConfiguration(
                "broker", "events", AmqpDeliveryMode.AT_LEAST_ONCE,
                AmqpSettlementMode.SETTLED, false, 10_001, 5_000));
    }
}
