package tech.kayys.wayang.api.integration;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.integration.spi.runtime.DeploymentReceipt;
import tech.kayys.wayang.integration.spi.runtime.DeploymentStatus;
import tech.kayys.wayang.integration.spi.runtime.IntegrationArtifact;
import tech.kayys.wayang.integration.spi.runtime.IntegrationRuntime;

/**
 * Durable orchestration for one Integration IR deployment.
 *
 * <p>Authorization is completed before touching the store or resolving the runtime. The durable
 * reservation is written before the engine side effect. Because the database and engine cannot
 * share a transaction, an exceptional runtime completion is recorded as UNKNOWN rather than
 * claiming that deployment definitely failed or retrying it automatically.
 */
public final class DurableIntegrationDeploymentService {

    private final IntegrationDeploymentStore store;
    private final String runtimeProviderId;
    private final Clock clock;

    public DurableIntegrationDeploymentService(
            IntegrationDeploymentStore store, String runtimeProviderId) {
        this(store, runtimeProviderId, Clock.systemUTC());
    }

    DurableIntegrationDeploymentService(
            IntegrationDeploymentStore store, String runtimeProviderId, Clock clock) {
        this.store = Objects.requireNonNull(store, "store");
        this.runtimeProviderId = requireText(runtimeProviderId, "runtimeProviderId");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public CompletionStage<DeploymentReceipt> deploy(
            Principal principal,
            IntegrationArtifact artifact,
            Supplier<? extends IntegrationRuntime> runtimeSupplier) {
        authorize(principal, artifact);
        Objects.requireNonNull(runtimeSupplier, "runtimeSupplier");

        Instant now = clock.instant();
        IntegrationDeploymentRecord proposed = new IntegrationDeploymentRecord(
                UUID.randomUUID().toString(), principal.tenantId(), artifact.integrationId(),
                artifact.version(), artifact.schemaVersion(), artifact.definitionDigest(),
                artifact.canonicalDefinitionJson(), runtimeProviderId, null,
                IntegrationDeploymentState.RESERVED, 1, now, now, null);

        final IntegrationDeploymentStore.Reservation reservation;
        try {
            reservation = store.reserve(proposed);
        } catch (IntegrationDeploymentConflictException conflict) {
            throw new ApiException(ApiException.Code.CONFLICT, conflict.getMessage());
        }

        IntegrationDeploymentRecord current = reservation.record();
        if (!reservation.created()) {
            if (current.state() == IntegrationDeploymentState.ACTIVE
                    && current.runtimeDeploymentId() != null) {
                return java.util.concurrent.CompletableFuture.completedFuture(
                        new DeploymentReceipt(current.runtimeDeploymentId(), current.integrationId(),
                                current.integrationVersion(), DeploymentStatus.ACTIVE, current.updatedAt()));
            }
            throw new ApiException(ApiException.Code.CONFLICT,
                    "An identical deployment already exists in state " + current.state()
                            + "; automatic replay is blocked until reconciliation resolves it");
        }

        final IntegrationRuntime runtime;
        final String runtimeInstanceId;
        try {
            runtime = Objects.requireNonNull(runtimeSupplier.get(), "runtimeSupplier returned null");
            runtimeInstanceId = requireText(
                    Objects.requireNonNull(runtime.descriptor(), "runtime descriptor must not be null").instanceId(),
                    "runtime descriptor instanceId");
        } catch (RuntimeException failure) {
            markUnknown(current, failure);
            return java.util.concurrent.CompletableFuture.failedFuture(failure);
        }

        current = store.transition(current.tenantId(), current.deploymentId(), current.revision(),
                IntegrationDeploymentState.DEPLOYING, null, runtimeInstanceId, null, clock.instant());
        final CompletionStage<DeploymentReceipt> deployment;
        try {
            deployment = Objects.requireNonNull(runtime.deploy(artifact), "runtime deploy returned null");
        } catch (RuntimeException failure) {
            markUnknown(current, failure);
            return java.util.concurrent.CompletableFuture.failedFuture(failure);
        }

        IntegrationDeploymentRecord deploying = current;
        return deployment.thenApply(receipt -> {
            validateReceipt(artifact, receipt);
            IntegrationDeploymentState nextState = switch (receipt.status()) {
                case ACTIVE -> IntegrationDeploymentState.ACTIVE;
                case DEPLOYING -> IntegrationDeploymentState.DEPLOYING;
                case FAILED -> IntegrationDeploymentState.FAILED;
                case UNKNOWN, STOPPING, STOPPED -> IntegrationDeploymentState.UNKNOWN;
            };
            String failureReason = switch (nextState) {
                case FAILED -> "Runtime reported deployment failure";
                case UNKNOWN -> "Runtime returned non-terminal deployment status " + receipt.status();
                default -> null;
            };
            store.transition(deploying.tenantId(), deploying.deploymentId(), deploying.revision(),
                    nextState, receipt.deploymentId(), failureReason, clock.instant());
            return receipt;
        }).exceptionallyCompose(failure -> {
            Throwable cause = unwrap(failure);
            markUnknown(deploying, cause);
            return java.util.concurrent.CompletableFuture.failedFuture(cause);
        });
    }

    private void authorize(Principal principal, IntegrationArtifact artifact) {
        if (principal == null) {
            throw new ApiException(ApiException.Code.UNAUTHORIZED, "Not authenticated");
        }
        Objects.requireNonNull(artifact, "artifact");
        if (!principal.can(Permission.INTEGRATION_DEPLOY)) {
            throw ApiException.forbidden(Permission.INTEGRATION_DEPLOY);
        }
        if (!principal.tenantId().equals(artifact.tenantId())) {
            throw new ApiException(ApiException.Code.FORBIDDEN, "No access to this integration tenant");
        }
    }

    private void markUnknown(IntegrationDeploymentRecord record, Throwable cause) {
        try {
            store.transition(record.tenantId(), record.deploymentId(), record.revision(),
                    IntegrationDeploymentState.UNKNOWN, null, safeFailure(cause), clock.instant());
        } catch (RuntimeException persistenceFailure) {
            cause.addSuppressed(persistenceFailure);
        }
    }

    private static void validateReceipt(IntegrationArtifact artifact, DeploymentReceipt receipt) {
        Objects.requireNonNull(receipt, "runtime returned a null deployment receipt");
        if (!artifact.integrationId().equals(receipt.integrationId())
                || !artifact.version().equals(receipt.integrationVersion())) {
            throw new IllegalStateException("Runtime receipt does not match the submitted integration identity");
        }
    }

    private static Throwable unwrap(Throwable failure) {
        return failure instanceof CompletionException && failure.getCause() != null
                ? failure.getCause() : failure;
    }

    private static String safeFailure(Throwable failure) {
        String message = failure.getMessage();
        String value = failure.getClass().getSimpleName()
                + (message == null || message.isBlank() ? "" : ": " + message);
        return value.length() <= 2048 ? value : value.substring(0, 2048);
    }

    private static String requireText(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value;
    }
}
