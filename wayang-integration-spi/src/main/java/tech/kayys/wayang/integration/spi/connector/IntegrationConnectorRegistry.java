package tech.kayys.wayang.integration.spi.connector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.TreeMap;

import tech.kayys.wayang.integration.spi.extension.ExtensionKind;
import tech.kayys.wayang.integration.spi.extension.IntegrationExtensionProvider;
import tech.kayys.wayang.integration.spi.extension.IntegrationExtensionRegistry;

/** Immutable registry resolving logical connector IDs to trusted, versioned providers. */
public final class IntegrationConnectorRegistry {
    private final Map<String, IntegrationConnectorProvider> providersByConnector;
    private final Map<String, ConnectorDescriptor> descriptors;

    public IntegrationConnectorRegistry(
            IntegrationExtensionRegistry extensions,
            Collection<? extends IntegrationConnectorProvider> providers) {
        Objects.requireNonNull(extensions, "extensions");
        Objects.requireNonNull(providers, "providers");
        Map<String, IntegrationConnectorProvider> indexedProviders = new TreeMap<>();
        Map<String, ConnectorDescriptor> indexedDescriptors = new TreeMap<>();
        for (IntegrationConnectorProvider provider : providers) {
            Objects.requireNonNull(provider, "providers must not contain null");
            var extension = Objects.requireNonNull(provider.descriptor(), "provider descriptor");
            IntegrationExtensionProvider registered = extensions.requireProvider(extension.extensionId());
            if (!registered.descriptor().equals(extension)) {
                throw new IllegalArgumentException("Connector provider descriptor differs from registered extension: "
                        + extension.extensionId());
            }
            if (!extension.kinds().contains(ExtensionKind.CONNECTOR)) {
                throw new IllegalArgumentException("Connector provider must declare CONNECTOR extension kind: "
                        + extension.extensionId());
            }
            Collection<ConnectorDescriptor> connectors = Objects.requireNonNull(
                    provider.connectors(), "provider connectors");
            if (connectors.isEmpty()) throw new IllegalArgumentException("Connector provider must expose at least one connector");
            for (ConnectorDescriptor descriptor : connectors) {
                Objects.requireNonNull(descriptor, "connector descriptor");
                if (indexedDescriptors.putIfAbsent(descriptor.connectorId(), descriptor) != null) {
                    throw new IllegalArgumentException("Duplicate connector identifier: " + descriptor.connectorId());
                }
                indexedProviders.put(descriptor.connectorId(), provider);
            }
        }
        this.providersByConnector = Collections.unmodifiableMap(indexedProviders);
        this.descriptors = Collections.unmodifiableMap(indexedDescriptors);
    }

    public static IntegrationConnectorRegistry discover(
            IntegrationExtensionRegistry extensions, ClassLoader classLoader) {
        Objects.requireNonNull(classLoader, "classLoader");
        List<IntegrationConnectorProvider> discovered = new ArrayList<>();
        ServiceLoader.load(IntegrationConnectorProvider.class, classLoader).forEach(discovered::add);
        return new IntegrationConnectorRegistry(extensions, discovered);
    }

    public List<ConnectorDescriptor> descriptors() {
        return List.copyOf(descriptors.values());
    }

    public boolean contains(String connectorId) {
        return connectorId != null && descriptors.containsKey(connectorId);
    }

    public ConnectorDescriptor requireDescriptor(String connectorId) {
        ConnectorDescriptor descriptor = descriptors.get(connectorId);
        if (descriptor == null) throw new IllegalArgumentException("Unknown connector: " + connectorId);
        return descriptor;
    }

    /** Returns the trusted extension identity needed for provenance and dependency closure. */
    public String providerId(String connectorId) {
        IntegrationConnectorProvider provider = providersByConnector.get(connectorId);
        if (provider == null) throw new IllegalArgumentException("Unknown connector: " + connectorId);
        return provider.descriptor().extensionId();
    }


    private static final class TenantBoundConnector implements IntegrationConnector {
        private final IntegrationConnector delegate;
        private final String tenantId;
        private final ConnectorDescriptor descriptor;
        private volatile boolean closed;

        private TenantBoundConnector(IntegrationConnector delegate, String tenantId,
                                     ConnectorDescriptor descriptor) {
            this.delegate = delegate;
            this.tenantId = tenantId;
            this.descriptor = descriptor;
        }

        @Override public ConnectorDescriptor descriptor() { return descriptor; }

        @Override
        public java.util.concurrent.CompletionStage<ConnectorResult> invoke(ConnectorInvocation invocation) {
            Objects.requireNonNull(invocation, "invocation");
            if (closed) return java.util.concurrent.CompletableFuture.failedFuture(
                    new IllegalStateException("Connector instance is closed"));
            if (!tenantId.equals(invocation.tenantId())) return java.util.concurrent.CompletableFuture.failedFuture(
                    new SecurityException("Connector invocation tenant does not match its configured tenant"));
            if (!invocation.deadline().isAfter(java.time.Instant.now())) {
                return java.util.concurrent.CompletableFuture.failedFuture(
                        new java.util.concurrent.TimeoutException("Connector invocation deadline has expired"));
            }
            ConnectorOperationDescriptor operation = descriptor.operations().get(invocation.operationId());
            if (operation == null) {
                return java.util.concurrent.CompletableFuture.failedFuture(
                        new IllegalArgumentException("Unsupported connector operation: " + invocation.operationId()));
            }
            if (!operation.version().equals(invocation.operationVersion())) {
                return java.util.concurrent.CompletableFuture.failedFuture(
                        new IllegalArgumentException("Unsupported connector operation version: "
                                + invocation.operationId() + "@" + invocation.operationVersion()));
            }
            try {
                return Objects.requireNonNull(delegate.invoke(invocation),
                        "Connector returned a null CompletionStage")
                        .thenApply(result -> Objects.requireNonNull(result, "Connector returned a null result"));
            } catch (RuntimeException failure) {
                return java.util.concurrent.CompletableFuture.failedFuture(failure);
            }
        }

        @Override public synchronized void close() {
            if (!closed) {
                closed = true;
                delegate.close();
            }
        }
    }

    public IntegrationConnector create(ConnectorConfiguration configuration) {
        Objects.requireNonNull(configuration, "configuration");
        IntegrationConnectorProvider provider = providersByConnector.get(configuration.connectorId());
        if (provider == null) throw new IllegalArgumentException("Unknown connector: " + configuration.connectorId());
        IntegrationConnector connector = Objects.requireNonNull(
                provider.create(configuration.connectorId(), configuration),
                "Connector provider returned null");
        try {
            ConnectorDescriptor expected = descriptors.get(configuration.connectorId());
            ConnectorDescriptor actual = Objects.requireNonNull(connector.descriptor(), "connector descriptor");
            if (!expected.equals(actual)) {
                throw new IllegalStateException("Connector instance descriptor does not match registered descriptor");
            }
            return new TenantBoundConnector(connector, configuration.tenantId(), expected);
        } catch (RuntimeException invalid) {
            try {
                connector.close();
            } catch (RuntimeException closeFailure) {
                invalid.addSuppressed(closeFailure);
            }
            throw new IllegalStateException("Connector provider returned an invalid instance: "
                    + configuration.connectorId(), invalid);
        }
    }
}
