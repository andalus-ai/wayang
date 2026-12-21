package tech.kayys.wayang.testkit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.ServiceHandler;
import tech.kayys.wayang.runtime.ToolOperationDescriptor;
import tech.kayys.wayang.runtime.ToolOperationDescriptor.Access;
import tech.kayys.wayang.runtime.ToolOperationDescriptor.SideEffect;

class OperationConnectorContractTest {

    private static final ServiceHandler.OperationKey READ = new ServiceHandler.OperationKey("read", "1.0.0");
    private static final ServiceHandler.OperationKey WRITE = new ServiceHandler.OperationKey("write", "1.0.0");

    @Test
    void acceptsExactReviewedMetadata() {
        assertDoesNotThrow(() -> OperationConnectorContract.assertDescriptorMetadata(
                List.of(descriptor("read", Access.READ, Set.of("scope.read"), true, SideEffect.NONE)),
                Map.of(READ, metadata(Access.READ, Set.of("scope.read"), true, SideEffect.NONE))));
    }

    @Test
    void rejectsMissingAndUnexpectedOperationIdentities() {
        var read = descriptor("read", Access.READ, Set.of(), true, SideEffect.NONE);
        var write = descriptor("write", Access.WRITE, Set.of("scope.write"), false, SideEffect.EXTERNAL);

        assertThrows(AssertionError.class, () -> OperationConnectorContract.assertDescriptorMetadata(
                List.of(read), Map.of(READ, metadata(Access.READ, Set.of(), true, SideEffect.NONE), WRITE,
                        metadata(Access.WRITE, Set.of("scope.write"), false, SideEffect.EXTERNAL))));
        assertThrows(AssertionError.class, () -> OperationConnectorContract.assertDescriptorMetadata(
                List.of(read, write), Map.of(READ, metadata(Access.READ, Set.of(), true, SideEffect.NONE))));
    }

    @Test
    void rejectsDuplicateDescriptorIdentity() {
        var read = descriptor("read", Access.READ, Set.of(), true, SideEffect.NONE);
        assertThrows(AssertionError.class, () -> OperationConnectorContract.assertDescriptorMetadata(
                List.of(read, read),
                Map.of(READ, metadata(Access.READ, Set.of(), true, SideEffect.NONE))));
    }

    @Test
    void rejectsEachMismatchedSecurityOrEffectField() {
        var actual = List.of(descriptor("read", Access.READ, Set.of("scope.read"), true, SideEffect.NONE));
        assertThrows(AssertionError.class, () -> OperationConnectorContract.assertDescriptorMetadata(actual,
                Map.of(READ, metadata(Access.WRITE, Set.of("scope.read"), true, SideEffect.NONE))));
        assertThrows(AssertionError.class, () -> OperationConnectorContract.assertDescriptorMetadata(actual,
                Map.of(READ, metadata(Access.READ, Set.of("scope.other"), true, SideEffect.NONE))));
        assertThrows(AssertionError.class, () -> OperationConnectorContract.assertDescriptorMetadata(actual,
                Map.of(READ, metadata(Access.READ, Set.of("scope.read"), false, SideEffect.NONE))));
        assertThrows(AssertionError.class, () -> OperationConnectorContract.assertDescriptorMetadata(actual,
                Map.of(READ, metadata(Access.READ, Set.of("scope.read"), true, SideEffect.EXTERNAL))));
    }

    @Test
    void rejectsNullDescriptorsAndInvalidExpectationCollections() {
        assertThrows(AssertionError.class, () -> OperationConnectorContract.assertDescriptorMetadata(
                java.util.Arrays.asList((ToolOperationDescriptor) null),
                Map.of(READ, metadata(Access.READ, Set.of(), true, SideEffect.NONE))));
        assertThrows(IllegalArgumentException.class,
                () -> OperationConnectorContract.assertDescriptorMetadata(List.of(), Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> OperationConnectorContract.assertDescriptorMetadata(null, Map.of(READ,
                        metadata(Access.READ, Set.of(), true, SideEffect.NONE))));
        assertThrows(NullPointerException.class, () -> new OperationConnectorContract.ExpectedMetadata(
                null, Set.of(), true, SideEffect.NONE));
        assertThrows(NullPointerException.class, () -> new OperationConnectorContract.ExpectedMetadata(
                Access.READ, null, true, SideEffect.NONE));
        assertThrows(NullPointerException.class, () -> new OperationConnectorContract.ExpectedMetadata(
                Access.READ, Set.of(), true, null));
    }

    @Test
    void expectedMetadataDefensivelyCopiesScopes() {
        var scopes = new java.util.HashSet<>(Set.of("scope.read"));
        var expected = metadata(Access.READ, scopes, true, SideEffect.NONE);
        scopes.add("scope.write");
        org.junit.jupiter.api.Assertions.assertEquals(Set.of("scope.read"), expected.requiredScopes());
        assertThrows(UnsupportedOperationException.class, () -> expected.requiredScopes().add("scope.admin"));
    }

    private static ToolOperationDescriptor descriptor(String operationId, Access access, Set<String> scopes,
            boolean idempotent, SideEffect sideEffect) {
        return new ToolOperationDescriptor("test", operationId, "1.0.0", operationId, "test operation",
                Map.of("type", "object"), Map.of("type", "object"), access, scopes, idempotent, sideEffect, "test");
    }

    private static OperationConnectorContract.ExpectedMetadata metadata(Access access, Set<String> scopes,
            boolean idempotent, SideEffect sideEffect) {
        return new OperationConnectorContract.ExpectedMetadata(access, scopes, idempotent, sideEffect);
    }
}
