package tech.kayys.wayang.api.integration;

import java.time.Instant;
import java.util.Objects;

/**
 * Conservatively reconciles lifecycle records left by a previous process.
 *
 * <p>The runtime SPI does not yet provide a provider-neutral recovery/reattachment contract.
 * Therefore this service never redeploys or claims that a persisted ACTIVE record is still
 * running. It marks process-bound observations UNKNOWN and leaves provider-specific recovery
 * to a later, explicit reconciliation capability.
 */
public final class IntegrationDeploymentStartupReconciler {

    public static final String RESTART_REASON =
            "Process restart detected; runtime state requires provider-specific reconciliation";

    private final IntegrationDeploymentStore store;

    public IntegrationDeploymentStartupReconciler(IntegrationDeploymentStore store) {
        this.store = Objects.requireNonNull(store, "store");
    }

    /**
     * Invalidates records last changed strictly before processStartedAt.
     * The store performs this as one atomic operation to avoid racing deployments created
     * after startup and to coordinate concurrent application replicas.
     */
    public int reconcile(Instant processStartedAt, Instant reconciledAt) {
        Objects.requireNonNull(processStartedAt, "processStartedAt");
        Objects.requireNonNull(reconciledAt, "reconciledAt");
        if (reconciledAt.isBefore(processStartedAt)) {
            throw new IllegalArgumentException("reconciledAt must not precede processStartedAt");
        }
        return store.markUnreconciledAsUnknown(processStartedAt, reconciledAt, RESTART_REASON);
    }
}
