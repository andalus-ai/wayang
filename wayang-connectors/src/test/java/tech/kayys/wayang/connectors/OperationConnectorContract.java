package tech.kayys.wayang.connectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntSupplier;

import tech.kayys.wayang.runtime.ServiceHandler;
import tech.kayys.wayang.runtime.ToolOperationDescriptor;

/**
 * Reusable contract assertions for connectors exposed as version-pinned agent tools.
 *
 * <p>Each connector test supplies concrete, valid inputs and an observable request probe.
 * This keeps the suite independent of HTTP clients while requiring real dispatch to occur.
 */
final class OperationConnectorContract {

    record Request(String method, String uri) { }

    @FunctionalInterface
    interface RequestProbe {
        Request last();
    }

    private OperationConnectorContract() { }

    static void assertDescriptorParity(String connectorType,
            ServiceHandler.OperationConnector connector,
            List<ToolOperationDescriptor> descriptors) {
        Set<ServiceHandler.OperationKey> advertised = connector.operations();
        assertTrue(advertised != null && !advertised.isEmpty(), "connector must advertise operations");
        assertEquals(advertised.size(), new HashSet<>(advertised).size(), "operation identities must be unique");

        Set<ServiceHandler.OperationKey> described = new HashSet<>();
        for (ToolOperationDescriptor descriptor : descriptors) {
            if (connectorType.equals(descriptor.connectorType())) {
                assertTrue(described.add(new ServiceHandler.OperationKey(descriptor.operationId(), descriptor.version())),
                        "duplicate descriptor: " + descriptor.operationId() + "@" + descriptor.version());
            }
        }
        assertEquals(advertised, described,
                "every executable operation must have exactly one descriptor, and vice versa");
    }

    static void assertPinnedDispatch(ServiceHandler.OperationConnector connector,
            String operationId, String version, Map<String, Object> config, Map<String, Object> inputs,
            String expectedMethod, String expectedUriFragment, IntSupplier requestCount, RequestProbe requestProbe)
            throws Exception {
        assertPinnedDispatch(connector, operationId, version, config, inputs, 1,
                expectedMethod, expectedUriFragment, requestCount, requestProbe);
    }

    static void assertPinnedDispatch(ServiceHandler.OperationConnector connector,
            String operationId, String version, Map<String, Object> config, Map<String, Object> inputs,
            int expectedRequestDelta, String expectedMethod, String expectedUriFragment,
            IntSupplier requestCount, RequestProbe requestProbe) throws Exception {
        assertTrue(connector.supportsOperation(operationId, version),
                "operation must be explicitly advertised: " + operationId + "@" + version);
        int before = requestCount.getAsInt();
        connector.callOperation(operationId, version, config, inputs);
        assertEquals(before + expectedRequestDelta, requestCount.getAsInt(),
                "successful operation must issue the expected number of requests");
        Request request = requestProbe.last();
        assertEquals(expectedMethod, request.method());
        assertTrue(request.uri().contains(expectedUriFragment), request.uri());
    }

    static void assertUnsupportedBeforeRequest(ServiceHandler.OperationConnector connector,
            String operationId, String version, Map<String, Object> config, Map<String, Object> inputs,
            IntSupplier requestCount) {
        int before = requestCount.getAsInt();
        assertThrows(ServiceHandler.ConnectorException.class,
                () -> connector.callOperation(operationId, version, config, inputs));
        assertEquals(before, requestCount.getAsInt(),
                "unsupported operation identities must be rejected before network access");
    }
}
