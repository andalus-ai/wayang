package tech.kayys.wayang.integration.ir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CanonicalIntegrationJsonTest {
    @Test
    void serializesFieldsInStableOrderAndSortsObjectKeys() {
        IntegrationDefinition first = definition(Map.of("zeta", "last", "alpha", "first"));
        IntegrationDefinition second = definition(Map.of("alpha", "first", "zeta", "last"));

        String canonical = CanonicalIntegrationJson.serialize(first);

        assertEquals(canonical, CanonicalIntegrationJson.serialize(second));
        assertTrue(canonical.indexOf("\"alpha\"") < canonical.indexOf("\"zeta\""));
        assertTrue(canonical.startsWith("{\"schemaVersion\":1,\"integrationId\":\"orders\""));
        assertTrue(!canonical.contains("\"expressions\""));
        assertTrue(!canonical.contains("\"branchKind\""));
        assertEquals(CanonicalIntegrationJson.sha256(first),
                CanonicalIntegrationJson.sha256(second));
    }

    @Test
    void escapesJsonControlCharactersAndPreservesUnicode() {
        IntegrationDefinition definition = definition(Map.of("message", "quote \" slash \\ line\n雪"));

        String canonical = CanonicalIntegrationJson.serialize(definition);

        assertTrue(canonical.contains("quote \\\" slash \\\\ line\\n雪"));
    }

    @Test
    void emitsExplicitNullsForOptionalFields() {
        String canonical = CanonicalIntegrationJson.serialize(definition(Map.of()));

        assertTrue(canonical.contains("\"targetEndpointId\":null"));
        assertTrue(canonical.contains("\"condition\":null"));
        assertTrue(canonical.contains("\"deadLetterEndpointId\":null"));
    }

    @Test
    void rejectsUnknownSchemaVersions() {
        IntegrationDefinition unsupported = new IntegrationDefinition(8, "orders", "8.0.0",
                List.of(), List.of());

        assertThrows(IllegalArgumentException.class,
                () -> CanonicalIntegrationJson.serialize(unsupported));
    }

    @Test
    void sha256UsesUtf8AndLowercaseHex() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                CanonicalIntegrationJson.sha256("abc"));
    }


    @Test
    void schemaV2IncludesTypedHttpConfigurationWithoutChangingV1Bytes() {
        HttpEndpointConfiguration http = new HttpEndpointConfiguration(
                "orders-api", HttpMethod.POST, "v1/orders/{orderId}",
                2_000, 5_000, 1_048_576, 2_097_152, HttpRedirectPolicy.DENY);
        EndpointDefinition endpoint = new EndpointDefinition("target", "http", EndpointRole.PRODUCER,
                Map.of(), Map.of(), http);
        IntegrationDefinition v2 = new IntegrationDefinition(2, "orders", "2.0.0",
                List.of(endpoint), List.of());

        String canonical = CanonicalIntegrationJson.serialize(v2);

        assertTrue(canonical.contains("\"httpConfiguration\":{"));
        assertTrue(canonical.contains("\"destinationPolicyId\":\"orders-api\""));
        assertTrue(canonical.contains("\"redirectPolicy\":\"DENY\""));
        assertTrue(CanonicalIntegrationJson.serialize(definition(Map.of())).contains("\"schemaVersion\":1"));
    }


    @Test
    void schemaV3SerializesTypedConditionExpressionsAndExplicitDefaultBranches() {
        ConditionExpression expression = new ConditionExpression(
                "is-priority", ConditionExpressionKind.HEADER_EQUALS, "X-Order-Tier", "priority");
        RouteEdge condition = new RouteEdge("router", "priority-send", null, "is-priority", false);
        RouteEdge fallback = new RouteEdge("router", "default-send", null, null, true);
        ErrorPolicy policy = new ErrorPolicy(new RetryPolicy(1, 0, 0, 1.0d, false), null, true);
        RouteDefinition route = new RouteDefinition("route", "in", "router",
                List.of(new RouteNode("router", "filter", Map.of(), null),
                        new RouteNode("priority-send", "to", Map.of(), "priority"),
                        new RouteNode("default-send", "to", Map.of(), "fallback")),
                List.of(condition, fallback), policy);
        IntegrationDefinition v3 = new IntegrationDefinition(3, "orders", "3.0.0",
                List.of(), List.of(route), List.of(expression));

        String canonical = CanonicalIntegrationJson.serialize(v3);

        assertTrue(canonical.contains("\"conditionExpressions\":[{"));
        assertTrue(canonical.contains("\"kind\":\"HEADER_EQUALS\""));
        assertTrue(canonical.contains("\"conditionExpressionId\":\"is-priority\""));
        assertTrue(canonical.contains("\"defaultBranch\":true"));
        assertTrue(!canonical.contains("\"expressions\":[{"));
        assertTrue(!canonical.contains("\"branchKind\":"));
    }

    @Test
    void schemaV4SerializesGovernedKafkaConfigurationAndRetainsV3Shape() {
        KafkaEndpointConfiguration kafka = new KafkaEndpointConfiguration(
                "approved-cluster", "orders.created", null, null,
                KafkaPayloadEncoding.UTF8, KafkaPayloadEncoding.BASE64,
                100, 30_000, 1_048_576);
        EndpointDefinition endpoint = new EndpointDefinition("orders-out", "kafka",
                EndpointRole.PRODUCER, Map.of(), Map.of(), null, kafka);
        IntegrationDefinition v4 = new IntegrationDefinition(4, "orders", "4.0.0",
                List.of(endpoint), List.of(), List.of());

        String canonical = CanonicalIntegrationJson.serialize(v4);

        assertTrue(canonical.contains("\"kafkaConfiguration\":{"));
        assertTrue(canonical.contains("\"clusterPolicyId\":\"approved-cluster\""));
        assertTrue(canonical.contains("\"topic\":\"orders.created\""));
        assertTrue(canonical.contains("\"offsetReset\":null"));
        assertTrue(canonical.contains("\"valueEncoding\":\"BASE64\""));
        assertTrue(CanonicalIntegrationJson.serialize(new IntegrationDefinition(3, "orders", "3.0.0",
                List.of(new EndpointDefinition("legacy", "kafka", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(), List.of())).contains("\"schemaVersion\":3"));
    }


    @Test
    void schemaV6SerializesJsonBodyPathConditionsWithoutChangingOlderShapes() {
        ConditionExpression bodyCondition = new ConditionExpression(
                "priority-order", ConditionExpressionKind.BODY_JSON_PATH_EQUALS,
                null, "$.order.priority", Character.toString('"') + "high" + '"');
        IntegrationDefinition v6 = new IntegrationDefinition(6, "orders", "6.0.0",
                List.of(), List.of(), List.of(bodyCondition));

        String canonical = CanonicalIntegrationJson.serialize(v6);

        assertTrue(canonical.contains("\"kind\":\"BODY_JSON_PATH_EQUALS\""));
        assertTrue(canonical.contains("\"headerName\":null"));
        assertTrue(canonical.contains("\"jsonPath\":\"$.order.priority\""));
        assertTrue(canonical.contains("\"expectedValue\":\"\\\"high\\\"\""));
        assertEquals(Character.toString('"') + "high" + '"', bodyCondition.expectedValue());
        assertEquals(64, CanonicalIntegrationJson.sha256(v6).length());
    }

    @Test
    void schemaV5SerializesJmsAndAmqpContracts() {
        JmsEndpointConfiguration jms = new JmsEndpointConfiguration(
                "jms-policy", "orders.in", JmsDestinationType.QUEUE,
                JmsDeliveryMode.PERSISTENT, JmsAcknowledgementMode.CLIENT,
                null, true, 2, 10_000);
        AmqpEndpointConfiguration amqp = new AmqpEndpointConfiguration(
                "amqp-policy", "orders.events", AmqpDeliveryMode.AT_LEAST_ONCE,
                AmqpSettlementMode.SETTLED, true, 100, 10_000);
        EndpointDefinition input = new EndpointDefinition("jms-in", "jms", EndpointRole.CONSUMER,
                Map.of(), Map.of(), null, null, jms, null);
        EndpointDefinition output = new EndpointDefinition("amqp-out", "amqp", EndpointRole.PRODUCER,
                Map.of(), Map.of(), null, null, null, amqp);
        IntegrationDefinition v5 = new IntegrationDefinition(5, "orders", "5.0.0",
                List.of(input, output), List.of());

        String canonical = CanonicalIntegrationJson.serialize(v5);

        assertTrue(canonical.contains("\"jmsConfiguration\":{"));
        assertTrue(canonical.contains("\"amqpConfiguration\":{"));
        assertTrue(canonical.contains("\"brokerPolicyId\":\"jms-policy\""));
        assertTrue(canonical.contains("\"settlementMode\":\"SETTLED\""));
        assertEquals(64, CanonicalIntegrationJson.sha256(v5).length());
    }


    @Test
    void schemaV7SerializesNumericJsonBodyConditions() {
        ConditionExpression numericCondition = new ConditionExpression(
                "high-value", ConditionExpressionKind.BODY_JSON_PATH_NUMBER_BETWEEN,
                null, "$.order.total", "[100.00,250.00]");
        IntegrationDefinition v7 = new IntegrationDefinition(7, "orders", "7.0.0",
                List.of(), List.of(), List.of(numericCondition));

        String canonical = CanonicalIntegrationJson.serialize(v7);

        assertTrue(canonical.contains("\"schemaVersion\":7"));
        assertTrue(canonical.contains("\"kind\":\"BODY_JSON_PATH_NUMBER_BETWEEN\""));
        assertTrue(canonical.contains("\"jsonPath\":\"$.order.total\""));
        assertTrue(canonical.contains("\"expectedValue\":\"[100.00,250.00]\""));
        assertEquals(64, CanonicalIntegrationJson.sha256(v7).length());
    }


    @Test
    void schemaV8SerializesJsonStringBodyConditions() {
        ConditionExpression stringCondition = new ConditionExpression(
                "reference-prefix", ConditionExpressionKind.BODY_JSON_PATH_STRING_STARTS_WITH,
                null, "$.order.reference", "\"ORD-\"");
        IntegrationDefinition v8 = new IntegrationDefinition(8, "orders", "8.0.0",
                List.of(), List.of(), List.of(stringCondition));

        String canonical = CanonicalIntegrationJson.serialize(v8);

        assertTrue(canonical.contains("\"schemaVersion\":8"));
        assertTrue(canonical.contains("\"kind\":\"BODY_JSON_PATH_STRING_STARTS_WITH\""));
        assertTrue(canonical.contains("\"jsonPath\":\"$.order.reference\""));
        assertTrue(canonical.contains("\"expectedValue\":\"\\\"ORD-\\\"\""));
        assertEquals(64, CanonicalIntegrationJson.sha256(v8).length());
    }

    private static IntegrationDefinition definition(Map<String, String> properties) {
        EndpointDefinition input = new EndpointDefinition("input", "http", EndpointRole.CONSUMER,
                properties, Map.of("apiToken", new SecretReference("vault", "wayang/orders/api-token")));
        EndpointDefinition output = new EndpointDefinition("output", "kafka", EndpointRole.PRODUCER,
                Map.of(), Map.of());
        RouteNode transform = new RouteNode("transform", "map", Map.of("expressionId", "normalize-order"), null);
        RouteNode send = new RouteNode("send", "to", Map.of(), "output");
        RouteDefinition route = new RouteDefinition("orders-route", "input", "transform",
                List.of(transform, send), List.of(new RouteEdge("transform", "send", null)),
                new ErrorPolicy(new RetryPolicy(3, 100, 1_000, 2.0d, true), null, true));
        return new IntegrationDefinition(1, "orders", "1.0.0",
                List.of(input, output), List.of(route));
    }
}
