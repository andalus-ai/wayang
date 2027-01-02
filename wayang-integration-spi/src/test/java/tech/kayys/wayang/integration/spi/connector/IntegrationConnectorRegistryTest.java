package tech.kayys.wayang.integration.spi.connector;

import org.junit.jupiter.api.Test;
import tech.kayys.wayang.integration.spi.extension.ExtensionKind;
import tech.kayys.wayang.integration.spi.extension.IntegrationExtensionDescriptor;
import tech.kayys.wayang.integration.spi.extension.IntegrationExtensionProvider;
import tech.kayys.wayang.integration.spi.extension.IntegrationExtensionRegistry;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IntegrationConnectorRegistryTest {
    private static final ConnectorDescriptor DESCRIPTOR = new ConnectorDescriptor(
            "acme.echo", "1.0.0", "Echo", "Test connector",
            Map.of("echo", new ConnectorOperationDescriptor(
                    "echo", "Echo payload", "{}", "{}", true, false)));

    @Test
    void createsEngineNeutralConnectorAndEnforcesTenantScope() {
        var provider = provider();
        var registry = registry(provider);
        assertEquals("acme.echo.provider", registry.providerId("acme.echo"));
        assertTrue(registry.contains("acme.echo"));
        var connector = registry.create(new ConnectorConfiguration(
                "acme.echo", "tenant-a", Map.of("mode", "test"), Map.of("token", "secret-ref")));
        var invocation = new ConnectorInvocation("inv-1", "tenant-a", "echo", "corr-1",
                null, Instant.now().plusSeconds(10), Map.of(), new byte[]{1, 2, 3});

        assertArrayEquals(new byte[]{1, 2, 3}, connector.invoke(invocation).toCompletableFuture().join().payload());
        var wrongTenant = new ConnectorInvocation("inv-2", "tenant-b", "echo", "corr-2",
                null, Instant.now().plusSeconds(10), Map.of(), new byte[0]);
        CompletionException tenantFailure = assertThrows(CompletionException.class,
                () -> connector.invoke(wrongTenant).toCompletableFuture().join());
        assertTrue(tenantFailure.getCause() instanceof SecurityException);
        connector.close();
        CompletionException closedFailure = assertThrows(CompletionException.class,
                () -> connector.invoke(invocation).toCompletableFuture().join());
        assertTrue(closedFailure.getCause() instanceof IllegalStateException);
    }

    @Test
    void rejectsUnknownOperationsBeforeCallingProvider() {
        var connector = registry(provider()).create(new ConnectorConfiguration(
                "acme.echo", "tenant-a", Map.of(), Map.of()));
        var invocation = new ConnectorInvocation("inv-1", "tenant-a", "delete-all", "corr-1",
                null, Instant.now().plusSeconds(10), Map.of(), new byte[0]);
        CompletionException failure = assertThrows(CompletionException.class,
                () -> connector.invoke(invocation).toCompletableFuture().join());
        assertTrue(failure.getCause() instanceof IllegalArgumentException);
    }

    @Test
    void rejectsDuplicateConnectorIdsAcrossProviders() {
        var first = provider("acme.echo.first");
        var second = provider("acme.echo.second");
        var extensions = new IntegrationExtensionRegistry(1, List.of(first, second));
        assertThrows(IllegalArgumentException.class,
                () -> new IntegrationConnectorRegistry(extensions, List.of(first, second)));
    }

    @Test
    void rejectsExpiredInvocationDeadlineBeforeCallingProvider() {
        var connector = registry(provider()).create(new ConnectorConfiguration(
                "acme.echo", "tenant-a", Map.of(), Map.of()));
        var invocation = new ConnectorInvocation("inv-expired", "tenant-a", "echo", "corr-expired",
                null, Instant.now().minusSeconds(1), Map.of(), new byte[0]);
        CompletionException failure = assertThrows(CompletionException.class,
                () -> connector.invoke(invocation).toCompletableFuture().join());
        assertTrue(failure.getCause() instanceof java.util.concurrent.TimeoutException);
    }

    @Test
    void rejectsConnectorOperationVersionMismatchBeforeProviderInvocation() {
        ConnectorDescriptor newer = new ConnectorDescriptor(
                "acme.echo", "1.0.0", "Echo", "Test connector",
                Map.of("echo", new ConnectorOperationDescriptor(
                        "echo", "2.0.0", "Echo", "{}", "{}", true, false)));
        var connector = registry(provider("acme.echo.provider", newer)).create(new ConnectorConfiguration(
                "acme.echo", "tenant-a", Map.of(), Map.of()));
        var invocation = new ConnectorInvocation("inv-version", "tenant-a", "echo", "1.0.0",
                "corr-version", null, Instant.now().plusSeconds(10), Map.of(), new byte[0]);
        CompletionException failure = assertThrows(CompletionException.class,
                () -> connector.invoke(invocation).toCompletableFuture().join());
        assertTrue(failure.getCause() instanceof IllegalArgumentException);
        assertTrue(failure.getCause().getMessage().contains("operation version"));
    }

    @Test
    void connectorPayloadsAreDefensivelyCopied() {
        byte[] payload = {4, 5, 6};
        var invocation = new ConnectorInvocation("inv-1", "tenant-a", "echo", "corr-1",
                null, Instant.now().plusSeconds(10), Map.of(), payload);
        payload[0] = 99;
        assertArrayEquals(new byte[]{4, 5, 6}, invocation.payload());
        byte[] returned = invocation.payload();
        returned[0] = 88;
        assertArrayEquals(new byte[]{4, 5, 6}, invocation.payload());
    }

    private static IntegrationConnectorRegistry registry(Provider provider) {
        return new IntegrationConnectorRegistry(
                new IntegrationExtensionRegistry(1, List.of(provider)), List.of(provider));
    }

    private static Provider provider() { return provider("acme.echo.provider", DESCRIPTOR); }
    private static Provider provider(String extensionId) { return provider(extensionId, DESCRIPTOR); }
    private static Provider provider(String extensionId, ConnectorDescriptor descriptor) {
        return new Provider(extensionId, descriptor);
    }

    private static final class Provider implements IntegrationConnectorProvider {
        private final IntegrationExtensionDescriptor extension;
        private final ConnectorDescriptor connectorDescriptor;

        private Provider(String extensionId, ConnectorDescriptor connectorDescriptor) {
            this.connectorDescriptor = connectorDescriptor;
            this.extension = new IntegrationExtensionDescriptor(
                extensionId, "1.0.0", 1, 1, 2,
                Set.of(ExtensionKind.CONNECTOR), Set.of(), List.of());
        }

        @Override public IntegrationExtensionDescriptor descriptor() { return extension; }
        @Override public java.util.Collection<ConnectorDescriptor> connectors() { return List.of(connectorDescriptor); }

        @Override
        public IntegrationConnector create(String connectorId, ConnectorConfiguration configuration) {
            if (!connectorDescriptor.connectorId().equals(connectorId)) throw new IllegalArgumentException("unknown connector");
            return new IntegrationConnector() {
                @Override public ConnectorDescriptor descriptor() { return connectorDescriptor; }
                @Override public CompletionStage<ConnectorResult> invoke(ConnectorInvocation invocation) {
                    return CompletableFuture.completedFuture(new ConnectorResult(
                            "SUCCESS", Map.of("media-type", "application/octet-stream"), invocation.payload()));
                }
                @Override public void close() { }
            };
        }
    }
}
