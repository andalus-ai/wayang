package tech.kayys.wayang.rest.integration;

import java.time.Instant;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import io.quarkus.runtime.StartupEvent;
import org.jboss.logging.Logger;

import tech.kayys.wayang.api.integration.IntegrationDeploymentStartupReconciler;
import tech.kayys.wayang.api.integration.IntegrationDeploymentStore;

/** Reconciles stale process-bound Integration IR deployment observations during application startup. */
@ApplicationScoped
public class IntegrationDeploymentStartupTask {

    private static final Logger LOG = Logger.getLogger(IntegrationDeploymentStartupTask.class);

    @Inject
    IntegrationDeploymentStore deploymentStore;

    void onStart(@Observes StartupEvent event) {
        Instant processStartedAt = Instant.now();
        int reconciled = new IntegrationDeploymentStartupReconciler(deploymentStore)
                .reconcile(processStartedAt, Instant.now());
        if (reconciled > 0) {
            LOG.warnf("Marked %d stale integration deployment records UNKNOWN after process restart", reconciled);
        }
    }
}
