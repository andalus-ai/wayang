package tech.kayys.wayang.api.integration;

import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.integration.spi.runtime.DeploymentReceipt;
import tech.kayys.wayang.integration.spi.runtime.IntegrationArtifact;
import tech.kayys.wayang.integration.spi.runtime.IntegrationRuntime;

/**
 * Authenticated application boundary for integration deployment.
 *
 * <p>The caller must supply a Principal already resolved by the server authentication boundary.
 * Artifact tenant metadata is checked against that principal; it is never used to establish identity.
 * Authentication-provider and engine-specific types deliberately do not cross this boundary.
 */
public final class IntegrationDeploymentService {

    /**
     * Deploys an artifact only when the authenticated principal is authorized for integration deployment
     * and the artifact is bound to that principal's tenant.
     */
    public CompletionStage<DeploymentReceipt> deploy(
            Principal principal, IntegrationArtifact artifact, IntegrationRuntime runtime) {
        Objects.requireNonNull(runtime, "runtime");
        return deploy(principal, artifact, () -> runtime);
    }

    /**
     * Resolves the runtime only after authentication, permission, and tenant checks pass. This keeps
     * unauthorized requests from initializing an engine or triggering provider side effects.
     */
    public CompletionStage<DeploymentReceipt> deploy(
            Principal principal, IntegrationArtifact artifact, Supplier<? extends IntegrationRuntime> runtimeSupplier) {
        if (principal == null) {
            throw new ApiException(ApiException.Code.UNAUTHORIZED, "Not authenticated");
        }
        Objects.requireNonNull(artifact, "artifact");
        Objects.requireNonNull(runtimeSupplier, "runtimeSupplier");

        if (!principal.can(Permission.INTEGRATION_DEPLOY)) {
            throw ApiException.forbidden(Permission.INTEGRATION_DEPLOY);
        }
        if (!principal.tenantId().equals(artifact.tenantId())) {
            throw new ApiException(ApiException.Code.FORBIDDEN, "No access to this integration tenant");
        }
        return Objects.requireNonNull(runtimeSupplier.get(), "runtimeSupplier returned null").deploy(artifact);
    }
}
