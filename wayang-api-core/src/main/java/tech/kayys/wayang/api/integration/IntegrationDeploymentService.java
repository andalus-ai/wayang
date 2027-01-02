package tech.kayys.wayang.api.integration;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import java.util.function.Supplier;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.integration.spi.runtime.DeploymentReceipt;
import tech.kayys.wayang.integration.spi.runtime.DeploymentStatus;
import tech.kayys.wayang.integration.spi.runtime.IntegrationArtifact;
import tech.kayys.wayang.integration.spi.runtime.IntegrationRuntime;
import tech.kayys.wayang.integration.spi.runtime.MessagingBrokerPolicyRequest;
import tech.kayys.wayang.api.integration.messaging.MessagingDeploymentSecurityCoordinator;

/**
 * Authenticated application boundary for integration deployment.
 *
 * <p>The caller must supply a Principal already resolved by the server authentication boundary.
 * Artifact tenant metadata is checked against that principal; it is never used to establish identity.
 * Authentication-provider and engine-specific types deliberately do not cross this boundary.</p>
 *
 * <p>The no-argument constructor retains the original runtime-only behavior for existing embedded
 * callers. Server deployments must use the store-backed constructor so reservation and runtime
 * outcomes are durably recorded before a deployment is reported as accepted.</p>
 */
public final class IntegrationDeploymentService {

    private final IntegrationDeploymentStore store;
    private final String runtimeProviderId;
    private final Clock clock;

    /** Compatibility constructor for callers that have not adopted durable deployment ownership. */
    public IntegrationDeploymentService() {
        this.store = null;
        this.runtimeProviderId = null;
        this.clock = Clock.systemUTC();
    }

    public IntegrationDeploymentService(IntegrationDeploymentStore store, String runtimeProviderId) {
        this(store, runtimeProviderId, Clock.systemUTC());
    }

    IntegrationDeploymentService(IntegrationDeploymentStore store, String runtimeProviderId, Clock clock) {
        this.store = Objects.requireNonNull(store, "store");
        this.runtimeProviderId = text(runtimeProviderId, "runtimeProviderId");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public CompletionStage<DeploymentReceipt> deploy(
            Principal principal, IntegrationArtifact artifact, IntegrationRuntime runtime) {
        return deploy(principal, artifact, () -> Objects.requireNonNull(runtime, "runtime"));
    }

    /**
     * Resolves the runtime only after authentication, permission, and tenant checks pass.
     * Unauthorized requests cannot initialize an engine or trigger provider side effects.
     */
    public CompletionStage<DeploymentReceipt> deploy(
            Principal principal, IntegrationArtifact artifact, Supplier<? extends IntegrationRuntime> runtimeSupplier) {
        authorize(principal, artifact);
        Objects.requireNonNull(runtimeSupplier, "runtimeSupplier");
        if (store == null) {
            return Objects.requireNonNull(runtimeSupplier.get(), "runtimeSupplier returned null").deploy(artifact);
        }
        return deployDurably(principal, artifact, runtimeSupplier);
    }


    /**
     * Messaging-specific deployment path. Policy, connection profile and credential authorization
     * complete before the runtime factory can initialize Camel or open any broker connection.
     * The credential lease is closed after the factory configures the client, and on every
     * duplicate-deployment, failure, or exceptional completion path.
     */
    public CompletionStage<DeploymentReceipt> deployMessaging(
            Principal principal,
            IntegrationArtifact artifact,
            MessagingBrokerPolicyRequest request,
            MessagingDeploymentSecurityCoordinator securityCoordinator,
            Function<MessagingDeploymentSecurityCoordinator.AuthorizedMessagingDeployment,
                    ? extends IntegrationRuntime> runtimeFactory) {
        Objects.requireNonNull(artifact, "artifact");
        Objects.requireNonNull(securityCoordinator, "securityCoordinator");
        Objects.requireNonNull(runtimeFactory, "runtimeFactory");
        return securityCoordinator.authorizeAndResolve(principal, artifact.tenantId(), request)
                .thenCompose(authorized -> {
                    try {
                        CompletionStage<DeploymentReceipt> deployment = deploy(principal, artifact, () -> {
                            try {
                                return Objects.requireNonNull(runtimeFactory.apply(authorized),
                                        "messaging runtime factory returned null");
                            } finally {
                                authorized.close();
                            }
                        });
                        return deployment.whenComplete((receipt, failure) -> authorized.close());
                    } catch (RuntimeException failure) {
                        authorized.close();
                        return CompletableFuture.failedFuture(failure);
                    }
                });
    }

    private static void authorize(Principal principal, IntegrationArtifact artifact) {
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

    private CompletionStage<DeploymentReceipt> deployDurably(
            Principal principal, IntegrationArtifact artifact, Supplier<? extends IntegrationRuntime> runtimeSupplier) {
        Instant now = clock.instant();
        IntegrationDeploymentRecord proposed = new IntegrationDeploymentRecord(
                UUID.randomUUID().toString(), principal.tenantId(), artifact.integrationId(), artifact.version(),
                artifact.schemaVersion(), artifact.definitionDigest(), artifact.canonicalDefinitionJson(),
                runtimeProviderId, null, IntegrationDeploymentState.RESERVED, 1, now, now, null);
        IntegrationDeploymentStore.Reservation reservation = store.reserve(proposed);
        IntegrationDeploymentRecord reserved = reservation.record();

        if (!reservation.created()) {
            if (reserved.state() == IntegrationDeploymentState.ACTIVE && reserved.runtimeDeploymentId() != null) {
                return CompletableFuture.completedFuture(new DeploymentReceipt(
                        reserved.runtimeDeploymentId(), reserved.integrationId(), reserved.integrationVersion(),
                        DeploymentStatus.ACTIVE, reserved.updatedAt()));
            }
            throw new ApiException(ApiException.Code.CONFLICT,
                    "An integration deployment already exists in state " + reserved.state()
                            + "; use deployment recovery or status operations instead of submitting it again");
        }

        final IntegrationRuntime runtime;
        try {
            // Reserve first: even runtime-provider initialization happens only after durable ownership.
            runtime = Objects.requireNonNull(runtimeSupplier.get(), "runtimeSupplier returned null");
        } catch (RuntimeException failure) {
            String reason = failure.getClass().getSimpleName() + ": " + String.valueOf(failure.getMessage());
            if (reason.length() > 2048) reason = reason.substring(0, 2048);
            store.transition(principal.tenantId(), reserved.deploymentId(), reserved.revision(),
                    IntegrationDeploymentState.FAILED, null, reason, clock.instant());
            throw failure;
        }

        IntegrationDeploymentRecord deploying = store.transition(
                principal.tenantId(), reserved.deploymentId(), reserved.revision(),
                IntegrationDeploymentState.DEPLOYING, null, null, clock.instant());

        final CompletionStage<DeploymentReceipt> runtimeResult;
        try {
            runtimeResult = Objects.requireNonNull(runtime.deploy(artifact),
                    "runtime returned a null deployment stage");
        } catch (RuntimeException failure) {
            markUnknown(deploying, failure);
            return CompletableFuture.failedFuture(failure);
        }

        return runtimeResult.handle((receipt, failure) -> {
            if (failure != null) {
                Throwable cause = unwrap(failure);
                markUnknown(deploying, cause);
                throw new CompletionException(cause);
            }
            if (receipt == null) {
                IllegalStateException missingReceipt =
                        new IllegalStateException("Runtime completed without a deployment receipt");
                markUnknown(deploying, missingReceipt);
                throw new CompletionException(missingReceipt);
            }
            if (!artifact.integrationId().equals(receipt.integrationId())
                    || !artifact.version().equals(receipt.integrationVersion())) {
                IllegalStateException mismatch = new IllegalStateException(
                        "Runtime receipt does not match the submitted integration identity");
                markUnknown(deploying, mismatch);
                throw new CompletionException(mismatch);
            }

            IntegrationDeploymentState nextState = switch (receipt.status()) {
                case ACTIVE -> IntegrationDeploymentState.ACTIVE;
                case DEPLOYING -> IntegrationDeploymentState.DEPLOYING;
                case FAILED -> IntegrationDeploymentState.FAILED;
                case UNKNOWN, STOPPING, STOPPED -> IntegrationDeploymentState.UNKNOWN;
            };
            String reason = nextState == IntegrationDeploymentState.FAILED
                    ? "Runtime reported deployment failure"
                    : nextState == IntegrationDeploymentState.UNKNOWN
                            ? "Runtime returned non-terminal deployment status " + receipt.status()
                            : null;
            store.transition(principal.tenantId(), deploying.deploymentId(), deploying.revision(),
                    nextState, receipt.deploymentId(), reason, clock.instant());
            return receipt;
        });
    }

    private void markUnknown(IntegrationDeploymentRecord deploying, Throwable failure) {
        String reason = failure.getClass().getSimpleName() + ": " + String.valueOf(failure.getMessage());
        if (reason.length() > 2048) reason = reason.substring(0, 2048);
        try {
            store.transition(deploying.tenantId(), deploying.deploymentId(), deploying.revision(),
                    IntegrationDeploymentState.UNKNOWN, null, reason, clock.instant());
        } catch (RuntimeException persistenceFailure) {
            failure.addSuppressed(persistenceFailure);
        }
    }

    private static Throwable unwrap(Throwable failure) {
        Throwable current = failure;
        while (current instanceof CompletionException && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static String text(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value;
    }
}
