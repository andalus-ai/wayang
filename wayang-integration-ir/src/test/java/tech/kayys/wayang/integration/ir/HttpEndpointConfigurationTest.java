package tech.kayys.wayang.integration.ir;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class HttpEndpointConfigurationTest {
    @Test
    void acceptsTypedProducerConfigurationWithoutNetworkAddress() {
        HttpEndpointConfiguration configuration = new HttpEndpointConfiguration(
                "orders-api", HttpMethod.POST, "v1/orders/{orderId}",
                2_000, 5_000, 1_048_576, 2_097_152, HttpRedirectPolicy.DENY);

        assertEquals("orders-api", configuration.destinationPolicyId());
        assertEquals(HttpMethod.POST, configuration.method());
        assertEquals("v1/orders/{orderId}", configuration.relativePath());
        assertEquals(HttpRedirectPolicy.DENY, configuration.redirectPolicy());
    }

    @Test
    void rejectsAbsoluteAndAuthorityBearingPaths() {
        assertInvalidPath("https://example.com/orders");
        assertInvalidPath("//example.com/orders");
        assertInvalidPath("/orders");
        assertInvalidPath("https:orders");
        assertInvalidPath("user@example.com/orders");
    }

    @Test
    void rejectsTraversalEncodedSeparatorsAndHeaderLikeControlCharacters() {
        assertInvalidPath("../admin");
        assertInvalidPath("orders/../admin");
        assertInvalidPath("orders/%2e%2e/admin");
        assertInvalidPath("orders%2fadmin");
        assertInvalidPath("orders\\admin");
        assertInvalidPath("orders\r\nX-Injected:value");
    }

    @Test
    void rejectsInvalidPlaceholderSyntax() {
        assertInvalidPath("orders/{bad-name}");
        assertInvalidPath("orders/{id");
        assertInvalidPath("orders/id}");
        assertInvalidPath("orders/{}");
    }

    @Test
    void enforcesTimeoutAndPayloadBounds() {
        assertThrows(IllegalArgumentException.class, () -> configuration(99, 1_000, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> configuration(1_000, 300_001, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> configuration(1_000, 1_000, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> configuration(1_000, 1_000, 1, 10_485_761));
    }

    private static void assertInvalidPath(String path) {
        assertThrows(IllegalArgumentException.class, () -> new HttpEndpointConfiguration(
                "orders-api", HttpMethod.GET, path, 1_000, 1_000, 1_024, 1_024,
                HttpRedirectPolicy.DENY));
    }

    private static HttpEndpointConfiguration configuration(int connect, int response,
            long requestBytes, long responseBytes) {
        return new HttpEndpointConfiguration("orders-api", HttpMethod.GET, "v1/orders",
                connect, response, requestBytes, responseBytes, HttpRedirectPolicy.DENY);
    }
}
