package tech.kayys.wayang.integration.spi.connector;

import java.util.concurrent.CompletionStage;

/** A tenant-scoped connector instance, independent of any particular integration engine. */
public interface IntegrationConnector extends AutoCloseable {
    ConnectorDescriptor descriptor();

    CompletionStage<ConnectorResult> invoke(ConnectorInvocation invocation);

    @Override
    void close();
}
