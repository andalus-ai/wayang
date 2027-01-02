package tech.kayys.wayang.rest.integration;

import java.time.Instant;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import io.quarkus.runtime.StartupEvent;
import org.jboss.logging.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import tech.kayys.wayang.api.integration.IntegrationDeploymentStartupReconciler;
import tech.kayys.wayang.api.integration.IntegrationDeploymentStore;

/** Reconciles stale process-bound Integration IR deployment observations during application startup. */
@ApplicationScoped
public class IntegrationDeploymentStartupTask {

    private static final Logger LOG = Logger.getLogger(IntegrationDeploymentStartupTask.class);

    @Inject
    IntegrationDeploymentStore deploymentStore;

    @ConfigProperty(name = "wayang.integration.recovery.single-instance", defaultValue = "false")
    boolean singleInstanceMode;

    @ConfigProperty(name = "wayang.store", defaultValue = "memory")
    String storeType;

    void onStart(@Observes StartupEvent event) {
        if (!singleInstanceMode) {
            if ("jdbc".equals(storeType)) {
                LOG.warn("Automatic integration deployment startup reconciliation is disabled. "
                        + "This protects healthy peer replicas; enable "
                        + "wayang.integration.recovery.single-instance=true only for a guaranteed single replica.");
            }
            return;
        }
        Instant processStartedAt = Instant.now();
        int reconciled = new IntegrationDeploymentStartupReconciler(deploymentStore, true)
                .reconcile(processStartedAt, Instant.now());
        if (reconciled > 0) {
            LOG.warnf("Marked %d stale integration deployment records UNKNOWN after single-instance process restart", reconciled);
        }
    }
}
