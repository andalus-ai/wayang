package tech.kayys.wayang.rest.integration;

import javax.sql.DataSource;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import tech.kayys.wayang.api.integration.IntegrationDeploymentStore;
import tech.kayys.wayang.store.jdbc.JdbcIntegrationDeploymentStore;
import tech.kayys.wayang.store.jdbc.JdbcSchema;

/** Provides the durable deployment ledger used by the authenticated REST deployment service. */
@ApplicationScoped
public class IntegrationDeploymentStoreProducer {

    @Inject
    DataSource dataSource;

    @Produces
    @ApplicationScoped
    IntegrationDeploymentStore integrationDeploymentStore() {
        // Initialize only this ledger's idempotent schema; unrelated stores retain their own lifecycle.
        JdbcSchema.applyIntegrationDeploymentSchema(dataSource);
        return new JdbcIntegrationDeploymentStore(dataSource);
    }
}
