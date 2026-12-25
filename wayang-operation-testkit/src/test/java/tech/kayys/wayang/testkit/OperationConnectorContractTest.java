package tech.kayys.wayang.testkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.ServiceHandler;
import tech.kayys.wayang.runtime.ToolOperationDescriptor;

class OperationConnectorContractTest {
    private static final ServiceHandler.OperationKey READ = new ServiceHandler.OperationKey("read", "1.0.0");

    @Test
    void descriptorParityAcceptsExactExecutableAndDescriptorSet() {
        var connector = new FakeConnector();
        OperationConnectorContract.assertDescriptorParity("sample", connector, List.of(descriptor()));
    }

    @Test
    void descriptorParityRejectsMissingAndExtraDescriptors() {
        var connector = new FakeConnector();
        assertThrows(AssertionError.class,
                () -> OperationConnectorContract.assertDescriptorParity("sample", connector, List.of()));
        assertThrows(AssertionError.class,
                () -> OperationConnectorContract.assertDescriptorParity("sample", connector,
                        List.of(descriptor(), descriptor("sample", "write", "1.0.0"))));
    }

    @Test
    void descriptorParityRejectsDuplicateAndNullDescriptors() {
        var connector = new FakeConnector();
        assertThrows(AssertionError.class,
                () -> OperationConnectorContract.assertDescriptorParity("sample", connector,
                        List.of(descriptor(), descriptor())));
        assertThrows(AssertionError.class,
                () -> OperationConnectorContract.assertDescriptorParity("sample", connector,
                        java.util.Arrays.asList((ToolOperationDescriptor) null)));
    }

    @Test
    void descriptorParityRejectsInvalidArgumentsAndIgnoresOtherConnectorTypes() {
        var connector = new FakeConnector();
        assertThrows(IllegalArgumentException.class,
                () -> OperationConnectorContract.assertDescriptorParity(" ", connector, List.of(descriptor())));
        assertThrows(IllegalArgumentException.class,
                () -> OperationConnectorContract.assertDescriptorParity("sample", null, List.of(descriptor())));
        assertThrows(IllegalArgumentException.class,
                () -> OperationConnectorContract.assertDescriptorParity("sample", connector, null));
        OperationConnectorContract.assertDescriptorParity("sample", connector,
                List.of(descriptor("other", "write", "1.0.0"), descriptor()));
    }

    @Test
    void descriptorMetadataAcceptsExactReviewedValues() {
        OperationConnectorContract.assertDescriptorMetadata(List.of(descriptor()), Map.of(READ, expected()));
    }

    @Test
    void descriptorMetadataRejectsMissingExtraDuplicateAndNullDescriptors() {
        var expected = Map.of(READ, expected());
        assertThrows(AssertionError.class,
                () -> OperationConnectorContract.assertDescriptorMetadata(List.of(), expected));
        assertThrows(AssertionError.class,
                () -> OperationConnectorContract.assertDescriptorMetadata(
                        List.of(descriptor(), descriptor("sample", "write", "1.0.0")), expected));
        assertThrows(AssertionError.class,
                () -> OperationConnectorContract.assertDescriptorMetadata(
                        List.of(descriptor(), descriptor()), expected));
        assertThrows(AssertionError.class,
                () -> OperationConnectorContract.assertDescriptorMetadata(
                        java.util.Arrays.asList((ToolOperationDescriptor) null), expected));
    }

    @Test
    void descriptorMetadataRejectsInvalidArgumentsAndNullExpectedEntry() {
        assertThrows(IllegalArgumentException.class,
                () -> OperationConnectorContract.assertDescriptorMetadata(null, Map.of(READ, expected())));
        assertThrows(IllegalArgumentException.class,
                () -> OperationConnectorContract.assertDescriptorMetadata(List.of(descriptor()), null));
        assertThrows(IllegalArgumentException.class,
                () -> OperationConnectorContract.assertDescriptorMetadata(List.of(descriptor()), Map.of()));
        Map<ServiceHandler.OperationKey, OperationConnectorContract.ExpectedMetadata> nullEntry = new HashMap<>();
        nullEntry.put(READ, null);
        assertThrows(AssertionError.class,
                () -> OperationConnectorContract.assertDescriptorMetadata(List.of(descriptor()), nullEntry));
    }

    @Test
    void descriptorMetadataChecksEverySecurityAndSideEffectField() {
        assertThrows(AssertionError.class, () -> OperationConnectorContract.assertDescriptorMetadata(
                List.of(descriptor()), Map.of(READ, new OperationConnectorContract.ExpectedMetadata(
                        ToolOperationDescriptor.Access.WRITE, Set.of("sample.read"), true,
                        ToolOperationDescriptor.SideEffect.NONE))));
        assertThrows(AssertionError.class, () -> OperationConnectorContract.assertDescriptorMetadata(
                List.of(descriptor()), Map.of(READ, new OperationConnectorContract.ExpectedMetadata(
                        ToolOperationDescriptor.Access.READ, Set.of("sample.write"), true,
                        ToolOperationDescriptor.SideEffect.NONE))));
        assertThrows(AssertionError.class, () -> OperationConnectorContract.assertDescriptorMetadata(
                List.of(descriptor()), Map.of(READ, new OperationConnectorContract.ExpectedMetadata(
                        ToolOperationDescriptor.Access.READ, Set.of("sample.read"), false,
                        ToolOperationDescriptor.SideEffect.NONE))));
        assertThrows(AssertionError.class, () -> OperationConnectorContract.assertDescriptorMetadata(
                List.of(descriptor()), Map.of(READ, new OperationConnectorContract.ExpectedMetadata(
                        ToolOperationDescriptor.Access.READ, Set.of("sample.read"), true,
                        ToolOperationDescriptor.SideEffect.EXTERNAL))));
    }

    @Test
    void expectedMetadataDefensivelyCopiesScopesAndRejectsNullFields() {
        var scopes = new java.util.HashSet<>(Set.of("sample.read"));
        var metadata = new OperationConnectorContract.ExpectedMetadata(
                ToolOperationDescriptor.Access.READ, scopes, true, ToolOperationDescriptor.SideEffect.NONE);
        scopes.add("sample.write");
        assertEquals(Set.of("sample.read"), metadata.requiredScopes());
        assertThrows(NullPointerException.class, () -> new OperationConnectorContract.ExpectedMetadata(
                null, Set.of(), true, ToolOperationDescriptor.SideEffect.NONE));
        assertThrows(NullPointerException.class, () -> new OperationConnectorContract.ExpectedMetadata(
                ToolOperationDescriptor.Access.READ, null, true, ToolOperationDescriptor.SideEffect.NONE));
        assertThrows(NullPointerException.class, () -> new OperationConnectorContract.ExpectedMetadata(
                ToolOperationDescriptor.Access.READ, Set.of(), true, null));
    }

    @Test
    void pinnedDispatchChecksExpectedRequestAndRoute() throws Exception {
        var connector = new FakeConnector();
        OperationConnectorContract.assertPinnedDispatch(connector, "read", "1.0.0",
                Map.of("operation", "delete"), Map.of("id", "42"), "GET", "/items/42",
                connector::requestCount, connector::lastRequest);
        assertEquals(1, connector.requestCount());
    }

    @Test
    void pinnedDispatchRejectsWrongCountMethodAndRoute() {
        var connector = new FakeConnector();
        assertThrows(AssertionError.class, () -> OperationConnectorContract.assertPinnedDispatch(
                connector, "read", "1.0.0", Map.of(), Map.of(), 2, "GET", "/items/42",
                connector::requestCount, connector::lastRequest));
        assertThrows(AssertionError.class, () -> OperationConnectorContract.assertPinnedDispatch(
                connector, "read", "1.0.0", Map.of(), Map.of(), "POST", "/items/42",
                connector::requestCount, connector::lastRequest));
        assertThrows(AssertionError.class, () -> OperationConnectorContract.assertPinnedDispatch(
                connector, "read", "1.0.0", Map.of(), Map.of(), "GET", "/wrong",
                connector::requestCount, connector::lastRequest));
    }

    @Test
    void pinnedDispatchRejectsUnsupportedIdentityAndInvalidProbeArguments() {
        var connector = new FakeConnector();
        assertThrows(AssertionError.class, () -> OperationConnectorContract.assertPinnedDispatch(
                connector, "read", "2.0.0", Map.of(), Map.of(), "GET", "/items/42",
                connector::requestCount, connector::lastRequest));
        var invalidDelta = assertThrows(IllegalArgumentException.class,
                () -> OperationConnectorContract.assertPinnedDispatch(
                        connector, "read", "1.0.0", Map.of(), Map.of(), 0, "GET", "/items/42",
                        connector::requestCount, connector::lastRequest));
        assertEquals("expectedRequestDelta must be positive", invalidDelta.getMessage());
        assertThrows(IllegalArgumentException.class, () -> OperationConnectorContract.assertPinnedDispatch(
                connector, "read", "1.0.0", Map.of(), Map.of(), "GET", "/items/42", connector::requestCount, null));
        assertEquals(0, connector.requestCount());
    }

    @Test
    void unsupportedOperationMustFailBeforeAnyRequest() {
        var connector = new FakeConnector();
        OperationConnectorContract.assertUnsupportedBeforeRequest(connector, "read", "2.0.0",
                Map.of(), Map.of(), connector::requestCount);
        assertEquals(0, connector.requestCount());
        assertThrows(IllegalArgumentException.class,
                () -> OperationConnectorContract.assertUnsupportedBeforeRequest(
                        connector, "read", "1.0.0", Map.of(), Map.of(), null));
    }

    private static OperationConnectorContract.ExpectedMetadata expected() {
        return new OperationConnectorContract.ExpectedMetadata(
                ToolOperationDescriptor.Access.READ, Set.of("sample.read"), true,
                ToolOperationDescriptor.SideEffect.NONE);
    }

    private static ToolOperationDescriptor descriptor() {
        return descriptor("sample", "read", "1.0.0");
    }

    private static ToolOperationDescriptor descriptor(String connector, String operation, String version) {
        return new ToolOperationDescriptor(connector, operation, version, operation, "test operation",
                Map.of("type", "object"), Map.of("type", "object"),
                ToolOperationDescriptor.Access.READ, Set.of("sample.read"), true,
                ToolOperationDescriptor.SideEffect.NONE, "test");
    }

    private static final class FakeConnector implements ServiceHandler.OperationConnector {
        private final AtomicInteger requests = new AtomicInteger();
        private final List<OperationConnectorContract.Request> observed = new ArrayList<>();

        @Override
        public Set<ServiceHandler.OperationKey> operations() {
            return Set.of(READ);
        }

        @Override
        public Map<String, Object> callOperation(String operationId, String operationVersion,
                Map<String, Object> config, Map<String, Object> inputs) throws Exception {
            if (!supportsOperation(operationId, operationVersion)) {
                throw new ServiceHandler.ConnectorException("unsupported operation", false);
            }
            requests.incrementAndGet();
            observed.add(new OperationConnectorContract.Request("GET", "/items/42"));
            return Map.of("id", "42");
        }

        @Override
        public Map<String, Object> call(Map<String, Object> inputs) {
            return Map.of();
        }

        int requestCount() {
            return requests.get();
        }

        OperationConnectorContract.Request lastRequest() {
            return observed.isEmpty() ? null : observed.get(observed.size() - 1);
        }
    }
}
