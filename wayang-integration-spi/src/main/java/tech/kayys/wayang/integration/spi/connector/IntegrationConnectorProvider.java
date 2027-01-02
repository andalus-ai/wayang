package tech.kayys.wayang.integration.spi.connector;

import java.util.Collection;

import tech.kayys.wayang.integration.spi.extension.IntegrationExtensionProvider;

/**
 * Trusted provider for engine-neutral connectors. Implementations may use native clients,
 * SDKs, HTTP libraries, database drivers, or an execution-engine adapter; Camel is optional.
 */
public interface IntegrationConnectorProvider extends IntegrationExtensionProvider {
    Collection<ConnectorDescriptor> connectors();

    IntegrationConnector create(String connectorId, ConnectorConfiguration configuration);
}
