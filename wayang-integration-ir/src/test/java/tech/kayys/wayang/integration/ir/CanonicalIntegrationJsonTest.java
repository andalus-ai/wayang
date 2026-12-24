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

        assertTrue(canonical.contains("quote \" slash \\\\ line\\n雪"));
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
        IntegrationDefinition unsupported = new IntegrationDefinition(4, "orders", "1.0.0",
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
    void schemaV3SerializesTypedExpressionsAndExplicitDefaultBranches() {
        ExpressionDefinition expression = new ExpressionDefinition(
                "is-priority", ConditionKind.HEADER_EQUALS, "X-Order-Tier", "priority");
        RouteEdge condition = new RouteEdge("router", "priority-send", "is-priority", BranchKind.CONDITION);
        RouteEdge fallback = new RouteEdge("router", "default-send", null, BranchKind.DEFAULT);
        ErrorPolicy policy = new ErrorPolicy(new RetryPolicy(1, 0, 0, 1.0d, false), null, true);
        RouteDefinition route = new RouteDefinition("route", "in", "router",
                List.of(new RouteNode("router", "wayang.content-based-router", Map.of(), null),
                        new RouteNode("priority-send", "wayang.send", Map.of(), "priority"),
                        new RouteNode("default-send", "wayang.send", Map.of(), "fallback")),
                List.of(condition, fallback), policy);
        IntegrationDefinition v3 = new IntegrationDefinition(3, "orders", "3.0.0",
                List.of(), List.of(route), List.of(expression));

        String canonical = CanonicalIntegrationJson.serialize(v3);

        assertTrue(canonical.contains("\\"expressions\\":[{"));
        assertTrue(canonical.contains("\\"kind\\":\\"HEADER_EQUALS\\""));
        assertTrue(canonical.contains("\\"branchKind\\":\\"CONDITION\\""));
        assertTrue(canonical.contains("\\"branchKind\\":\\"DEFAULT\\""));
        assertEquals(BranchKind.DEFAULT, fallback.branchKind());
        assertEquals("is-priority", condition.condition());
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
