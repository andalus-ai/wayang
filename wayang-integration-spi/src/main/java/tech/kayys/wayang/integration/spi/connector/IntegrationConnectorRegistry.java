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

    public ConnectorDescriptor requireDescriptor(String connectorId) {
        ConnectorDescriptor descriptor = descriptors.get(connectorId);
        if (descriptor == null) throw new IllegalArgumentException("Unknown connector: " + connectorId);
        return descriptor;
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
            return connector;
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
