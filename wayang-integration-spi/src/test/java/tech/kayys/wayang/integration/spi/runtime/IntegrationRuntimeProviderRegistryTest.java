package tech.kayys.wayang.integration.spi.runtime;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IntegrationRuntimeProviderRegistryTest {

    @Test
    void exposesProviderIdsInDeterministicOrder() {
        var registry = new IntegrationRuntimeProviderRegistry(List.of(
                provider("zeta"), provider("alpha")));

        assertEquals(List.of("alpha", "zeta"), registry.providerIds());
        assertTrue(registry.contains("alpha"));
        assertFalse(registry.contains("missing"));
    }

    @Test
    void rejectsDuplicateProviderIds() {
        assertThrows(IllegalStateException.class, () ->
                new IntegrationRuntimeProviderRegistry(List.of(
                        provider("camel"), provider("camel"))));
    }

    @Test
    void rejectsMalformedProviderIds() {
        assertThrows(IllegalArgumentException.class, () ->
                new IntegrationRuntimeProviderRegistry(List.of(provider("Camel Core"))));
    }

    @Test
    void createsRuntimeOnlyThroughRegisteredProvider() {
        var registry = new IntegrationRuntimeProviderRegistry(List.of(provider("camel-core")));

        try (IntegrationRuntime runtime = registry.create("camel-core", RuntimeConfiguration.empty())) {
            assertEquals("test-runtime", runtime.descriptor().runtimeId());
        }
        assertThrows(IllegalArgumentException.class, () ->
                registry.create("unregistered", RuntimeConfiguration.empty()));
    }

    private static IntegrationRuntimeProvider provider(String id) {
        return new IntegrationRuntimeProvider() {
            @Override
            public String providerId() {
                return id;
            }

            @Override
            public IntegrationRuntime create(RuntimeConfiguration configuration) {
                return new TestRuntime();
            }
        };
    }

    private static final class TestRuntime implements IntegrationRuntime {
        private boolean closed;

        @Override
        public RuntimeDescriptor descriptor() {
            return new RuntimeDescriptor("test-runtime", "test-engine", "1.0.0", java.util.Set.of());
        }

        @Override
        public java.util.concurrent.CompletionStage<DeploymentReceipt> deploy(IntegrationArtifact artifact) {
            return CompletableFuture.failedFuture(new UnsupportedOperationException());
        }

        @Override
        public java.util.concurrent.CompletionStage<Void> undeploy(String deploymentId) {
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public Optional<DeploymentStatus> status(String deploymentId) {
            return Optional.empty();
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
