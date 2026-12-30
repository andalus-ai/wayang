package tech.kayys.wayang.rest.integration;

import javax.sql.DataSource;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import tech.kayys.wayang.api.integration.IntegrationDeploymentStore;
import tech.kayys.wayang.store.jdbc.JdbcIntegrationDeploymentStore;
import tech.kayys.wayang.store.jdbc.JdbcSchema;

/** Provides the configured Integration IR deployment ledger implementation. */
@ApplicationScoped
public class IntegrationDeploymentStoreProducer {

    @ConfigProperty(name = "wayang.store", defaultValue = "memory")
    String storeType;

    @Inject
    Instance<DataSource> dataSource;

    @Produces
    @ApplicationScoped
    IntegrationDeploymentStore integrationDeploymentStore() {
        return switch (storeType) {
            case "memory" -> new IntegrationDeploymentStore.InMemory();
            case "jdbc" -> jdbcStore();
            default -> throw new IllegalStateException(
                    "Unsupported wayang.store value for integration deployments: " + storeType);
        };
    }

    private IntegrationDeploymentStore jdbcStore() {
        DataSource configured = dataSource.get();
        // Initialize only this ledger's idempotent schema; unrelated stores retain their own lifecycle.
        JdbcSchema.applyIntegrationDeploymentSchema(configured);
        return new JdbcIntegrationDeploymentStore(configured);
    }
}
