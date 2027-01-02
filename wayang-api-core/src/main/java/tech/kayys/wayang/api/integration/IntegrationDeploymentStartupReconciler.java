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
    private final boolean singleInstanceMode;

    /** Defaults to fail-closed: shared deployment state is not mutated without explicit opt-in. */
    public IntegrationDeploymentStartupReconciler(IntegrationDeploymentStore store) {
        this(store, false);
    }

    public IntegrationDeploymentStartupReconciler(IntegrationDeploymentStore store, boolean singleInstanceMode) {
        this.store = Objects.requireNonNull(store, "store");
        this.singleInstanceMode = singleInstanceMode;
    }

    /**
     * Invalidates records last changed strictly before processStartedAt.
     * The update is atomic but cannot distinguish an old process from another healthy replica.
     * This global operation is safe only for a guaranteed single-replica deployment; multi-replica
     * recovery requires runtime-instance leases and fencing.
     */
    public int reconcile(Instant processStartedAt, Instant reconciledAt) {
        if (!singleInstanceMode) {
            throw new IllegalStateException("Automatic startup reconciliation requires explicit single-instance mode");
        }
        Objects.requireNonNull(processStartedAt, "processStartedAt");
        Objects.requireNonNull(reconciledAt, "reconciledAt");
        if (reconciledAt.isBefore(processStartedAt)) {
            throw new IllegalArgumentException("reconciledAt must not precede processStartedAt");
        }
        return store.markUnreconciledAsUnknown(processStartedAt, reconciledAt, RESTART_REASON);
    }
}
