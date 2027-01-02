package tech.kayys.wayang.api.integration;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.function.Supplier;

import tech.kayys.wayang.integration.spi.runtime.DeploymentStatus;
import tech.kayys.wayang.integration.spi.runtime.IntegrationRuntime;

/**
 * Applies the conservative lifecycle policy for provider observations of durable UNKNOWN records.
 *
 * <p>Only an exact provider/runtime-instance inspection may reach this class. Tenant ownership is
 * established by the tenant-scoped store lookup. Every mutation uses the revision read before
 * inspection; a concurrent writer wins and is never overwritten or retried implicitly.
 */
public final class IntegrationDeploymentReconciliationService {

    private final IntegrationDeploymentStore store;
    private final ProviderAwareIntegrationDeploymentInspector inspector;
    private final Clock clock;

    public IntegrationDeploymentReconciliationService(IntegrationDeploymentStore store) {
        this(store, new ProviderAwareIntegrationDeploymentInspector(), Clock.systemUTC());
    }

    public IntegrationDeploymentReconciliationService(
            IntegrationDeploymentStore store,
            ProviderAwareIntegrationDeploymentInspector inspector,
            Clock clock) {
        this.store = Objects.requireNonNull(store, "store");
        this.inspector = Objects.requireNonNull(inspector, "inspector");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Reconciles one tenant-owned deployment. A missing ID is intentionally indistinguishable
     * from an ID owned by another tenant.
     */
    public Result reconcile(
            String tenantId,
            String deploymentId,
            String selectedProviderId,
            Supplier<? extends IntegrationRuntime> runtimeSupplier) {
        requireText(tenantId, "tenantId");
        requireText(deploymentId, "deploymentId");

        var found = store.findByDeploymentId(tenantId, deploymentId);
        if (found.isEmpty()) {
            return Result.of(Outcome.DEPLOYMENT_NOT_FOUND_FOR_TENANT);
        }

        IntegrationDeploymentRecord current = found.get();
        ProviderAwareIntegrationDeploymentInspector.Result inspected =
                inspector.inspect(current, selectedProviderId, runtimeSupplier);

        if (inspected.outcome() != ProviderAwareIntegrationDeploymentInspector.Outcome.PRESENT_ON_MATCHED_INSTANCE
                && inspected.outcome() != ProviderAwareIntegrationDeploymentInspector.Outcome.NOT_FOUND_ON_MATCHED_INSTANCE) {
            return Result.of(mapUnresolved(inspected.outcome()));
        }

        IntegrationDeploymentState nextState;
        Outcome success;
        if (inspected.outcome()
                == ProviderAwareIntegrationDeploymentInspector.Outcome.NOT_FOUND_ON_MATCHED_INSTANCE) {
            nextState = IntegrationDeploymentState.STOPPED;
            success = Outcome.RECONCILED_STOPPED;
        } else {
            DeploymentStatus observed = inspected.observation().status();
            switch (observed) {
                case DEPLOYING -> {
                    nextState = IntegrationDeploymentState.DEPLOYING;
                    success = Outcome.RECONCILED_DEPLOYING;
                }
                case ACTIVE -> {
                    nextState = IntegrationDeploymentState.ACTIVE;
                    success = Outcome.RECONCILED_ACTIVE;
                }
                case STOPPING -> {
                    nextState = IntegrationDeploymentState.STOPPING;
                    success = Outcome.RECONCILED_STOPPING;
                }
                case STOPPED -> {
                    nextState = IntegrationDeploymentState.STOPPED;
                    success = Outcome.RECONCILED_STOPPED;
                }
                case FAILED -> {
                    return Result.of(Outcome.PROVIDER_FAILED_UNRESOLVED);
                }
                case UNKNOWN -> {
                    return Result.of(Outcome.PROVIDER_UNKNOWN_UNRESOLVED);
                }
                default -> throw new IllegalStateException("Unhandled runtime deployment status: " + observed);
            }
        }

        try {
            IntegrationDeploymentRecord updated = store.transition(
                    tenantId, deploymentId, current.revision(), nextState,
                    null, null, null, Instant.now(clock));
            return new Result(success, updated);
        } catch (IntegrationDeploymentConcurrencyException concurrent) {
            return Result.of(Outcome.CONCURRENT_UPDATE);
        } catch (IntegrationDeploymentConflictException conflict) {
            return Result.of(Outcome.STORE_CONFLICT);
        }
    }

    private static Outcome mapUnresolved(ProviderAwareIntegrationDeploymentInspector.Outcome outcome) {
        return switch (outcome) {
            case NOT_UNKNOWN -> Outcome.NOT_ELIGIBLE;
            case PROVIDER_MISMATCH -> Outcome.PROVIDER_MISMATCH;
            case LEGACY_INSTANCE_UNBOUND -> Outcome.LEGACY_INSTANCE_UNBOUND;
            case RUNTIME_DEPLOYMENT_ID_MISSING -> Outcome.RUNTIME_DEPLOYMENT_ID_MISSING;
            case RUNTIME_INSTANCE_MISMATCH -> Outcome.RUNTIME_INSTANCE_MISMATCH;
            case RUNTIME_UNAVAILABLE -> Outcome.RUNTIME_UNAVAILABLE;
            case INSPECTION_UNSUPPORTED -> Outcome.INSPECTION_UNSUPPORTED;
            case PRESENT_ON_MATCHED_INSTANCE, NOT_FOUND_ON_MATCHED_INSTANCE ->
                throw new IllegalArgumentException("Matched provider observations must be reconciled");
        };
    }

    private static String requireText(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value;
    }

    public enum Outcome {
        DEPLOYMENT_NOT_FOUND_FOR_TENANT,
        NOT_ELIGIBLE,
        PROVIDER_MISMATCH,
        LEGACY_INSTANCE_UNBOUND,
        RUNTIME_DEPLOYMENT_ID_MISSING,
        RUNTIME_INSTANCE_MISMATCH,
        RUNTIME_UNAVAILABLE,
        INSPECTION_UNSUPPORTED,
        PROVIDER_FAILED_UNRESOLVED,
        PROVIDER_UNKNOWN_UNRESOLVED,
        RECONCILED_DEPLOYING,
        RECONCILED_ACTIVE,
        RECONCILED_STOPPING,
        RECONCILED_STOPPED,
        CONCURRENT_UPDATE,
        STORE_CONFLICT
    }

    public record Result(Outcome outcome, IntegrationDeploymentRecord updatedRecord) {
        public Result {
            Objects.requireNonNull(outcome, "outcome");
            boolean reconciled = switch (outcome) {
                case RECONCILED_DEPLOYING, RECONCILED_ACTIVE, RECONCILED_STOPPING, RECONCILED_STOPPED -> true;
                default -> false;
            };
            if (reconciled != (updatedRecord != null)) {
                throw new IllegalArgumentException("updatedRecord must be present only for successful reconciliation");
            }
        }

        private static Result of(Outcome outcome) {
            return new Result(outcome, null);
        }
    }
}
