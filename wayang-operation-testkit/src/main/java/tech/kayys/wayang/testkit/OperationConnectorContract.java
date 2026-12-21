package tech.kayys.wayang.testkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntSupplier;

import tech.kayys.wayang.runtime.ServiceHandler;
import tech.kayys.wayang.runtime.ToolOperationDescriptor;

/**
 * Reusable JUnit 5 assertions for version-pinned agent-tool connector implementations.
 *
 * <p>Consumers add {@code wayang-operation-testkit} with Maven {@code test} scope and
 * supply concrete valid inputs plus an observable request probe. The kit intentionally
 * knows nothing about HTTP clients, OAuth transports, or a connector's implementation.
 */
public final class OperationConnectorContract {

    /** Minimal transport observation used by connector-specific fake-server tests. */
    public record Request(String method, String uri) { }

    @FunctionalInterface
    public interface RequestProbe {
        Request last();
    }

    private OperationConnectorContract() { }

    /**
     * Ensures the connector's executable id/version pairs and its published descriptors
     * match exactly, with no duplicate descriptor identities.
     */
    public static void assertDescriptorParity(String connectorType,
            ServiceHandler.OperationConnector connector,
            List<ToolOperationDescriptor> descriptors) {
        if (connectorType == null || connectorType.isBlank()) {
            throw new IllegalArgumentException("connectorType must not be blank");
        }
        if (connector == null || descriptors == null) {
            throw new IllegalArgumentException("connector and descriptors are required");
        }
        Set<ServiceHandler.OperationKey> advertised = connector.operations();
        assertTrue(advertised != null && !advertised.isEmpty(),
                "connector must advertise operations");

        Set<ServiceHandler.OperationKey> described = new HashSet<>();
        for (ToolOperationDescriptor descriptor : descriptors) {
            if (descriptor == null) {
                throw new AssertionError("operation descriptors must not contain null");
            }
            if (connectorType.equals(descriptor.connectorType())) {
                assertTrue(described.add(new ServiceHandler.OperationKey(
                                descriptor.operationId(), descriptor.version())),
                        "duplicate descriptor: " + descriptor.operationId() + "@" + descriptor.version());
            }
        }
        assertEquals(advertised, described,
                "every executable operation must have exactly one descriptor, and vice versa");
    }

    /** Exercises one pinned operation and verifies its observable request count and route. */
    public static void assertPinnedDispatch(ServiceHandler.OperationConnector connector,
            String operationId, String version, Map<String, Object> config, Map<String, Object> inputs,
            String expectedMethod, String expectedUriFragment, IntSupplier requestCount, RequestProbe requestProbe)
            throws Exception {
        assertPinnedDispatch(connector, operationId, version, config, inputs, 1,
                expectedMethod, expectedUriFragment, requestCount, requestProbe);
    }

    /**
     * Asserts a pinned dispatch with an explicit request-count delta for operations that
     * legitimately make more than one transport request (for example list-then-fetch).
     */
    public static void assertPinnedDispatch(ServiceHandler.OperationConnector connector,
            String operationId, String version, Map<String, Object> config, Map<String, Object> inputs,
            int expectedRequestDelta, String expectedMethod, String expectedUriFragment,
            IntSupplier requestCount, RequestProbe requestProbe) throws Exception {
        if (connector == null || requestCount == null || requestProbe == null) {
            throw new IllegalArgumentException("connector and request probes are required");
        }
        assertTrue(expectedRequestDelta > 0, "expectedRequestDelta must be positive");
        assertTrue(connector.supportsOperation(operationId, version),
                "operation must be explicitly advertised: " + operationId + "@" + version);
        int before = requestCount.getAsInt();
        connector.callOperation(operationId, version, config, inputs);
        assertEquals(before + expectedRequestDelta, requestCount.getAsInt(),
                "successful operation must issue the expected number of requests");
        Request request = requestProbe.last();
        assertTrue(request != null, "request probe must return the last observed request");
        assertEquals(expectedMethod, request.method());
        assertTrue(request.uri().contains(expectedUriFragment), request.uri());
    }

    /** Verifies unsupported operation ids or versions fail before any transport request. */
    public static void assertUnsupportedBeforeRequest(ServiceHandler.OperationConnector connector,
            String operationId, String version, Map<String, Object> config, Map<String, Object> inputs,
            IntSupplier requestCount) {
        if (connector == null || requestCount == null) {
            throw new IllegalArgumentException("connector and request counter are required");
        }
        int before = requestCount.getAsInt();
        assertThrows(ServiceHandler.ConnectorException.class,
                () -> connector.callOperation(operationId, version, config, inputs));
        assertEquals(before, requestCount.getAsInt(),
                "unsupported operation identities must be rejected before network access");
    }
}
