package tech.kayys.wayang.rest;

import java.util.concurrent.CompletionException;

import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import io.smallrye.common.annotation.Blocking;
import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.integration.DurableIntegrationDeploymentService;
import tech.kayys.wayang.api.integration.IntegrationDeploymentReconciliationService;
import tech.kayys.wayang.api.integration.IntegrationDeploymentRecord;
import tech.kayys.wayang.api.integration.IntegrationDeploymentStore;
import tech.kayys.wayang.integration.ir.CanonicalIntegrationJson;
import tech.kayys.wayang.integration.ir.IntegrationDefinition;
import tech.kayys.wayang.integration.spi.runtime.DeploymentReceipt;
import tech.kayys.wayang.integration.spi.runtime.IntegrationArtifact;
import tech.kayys.wayang.rest.integration.IntegrationRuntimeRegistry;

/** Authenticated deployment endpoints for the engine-neutral Integration IR API. */
@Path("/api/v1/integrations")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Blocking
public class IntegrationResource {

    @Inject
    Principals principals;

    @Inject
    IntegrationRuntimeRegistry runtimes;

    @Inject
    IntegrationDeploymentStore deploymentStore;

    @ConfigProperty(name = "wayang.integration.runtime.provider", defaultValue = "apache-camel-core")
    String runtimeProviderId;

    @POST
    @Path("/deployments")
    public Response deploy(IntegrationDefinition definition) {
        if (definition == null) {
            throw ApiException.badRequest("Integration Definition body is required");
        }

        Principal principal = principals.current();
        final String canonicalJson;
        final String digest;
        try {
            canonicalJson = CanonicalIntegrationJson.serialize(definition);
            digest = CanonicalIntegrationJson.sha256(canonicalJson);
        } catch (IllegalArgumentException failure) {
            throw new ApiException(ApiException.Code.VALIDATION_FAILED, failure.getMessage());
        }

        IntegrationArtifact artifact = new IntegrationArtifact(
                definition.integrationId(), principal.tenantId(), definition.version(),
                definition.schemaVersion(), digest, canonicalJson);
        try {
            DurableIntegrationDeploymentService deployments =
                    new DurableIntegrationDeploymentService(deploymentStore, runtimeProviderId);
            DeploymentReceipt receipt = deployments.deploy(principal, artifact, runtimes::runtime)
                    .toCompletableFuture().join();
            Response.Status responseStatus = switch (receipt.status()) {
                case ACTIVE -> Response.Status.CREATED;
                case DEPLOYING, UNKNOWN, STOPPING, STOPPED -> Response.Status.ACCEPTED;
                case FAILED -> Response.Status.BAD_GATEWAY;
            };
            return Response.status(responseStatus).entity(receipt).build();
        } catch (IllegalArgumentException failure) {
            throw new ApiException(ApiException.Code.VALIDATION_FAILED, failure.getMessage());
        } catch (CompletionException failure) {
            Throwable cause = failure.getCause() == null ? failure : failure.getCause();
            if (cause instanceof IllegalArgumentException) {
                throw new ApiException(ApiException.Code.VALIDATION_FAILED, cause.getMessage());
            }
            throw new ApiException(ApiException.Code.UNAVAILABLE, "Integration runtime could not accept the deployment");
        }
    }

    /**
     * Returns only the caller tenant's persisted deployment summary. This endpoint deliberately
     * does not inspect or initialize a runtime and never exposes canonical definition contents,
     * runtime deployment IDs, or provider-internal handles.
     */
    @GET
    @Path("/deployments/{deploymentId}")
    public IntegrationDeploymentStatusView deploymentStatus(@PathParam("deploymentId") String deploymentId) {
        Principal principal = principals.current();
        if (!principal.can(Permission.INTEGRATION_READ)) {
            throw ApiException.forbidden(Permission.INTEGRATION_READ);
        }
        if (deploymentId == null || deploymentId.isBlank() || deploymentId.length() > 128) {
            throw ApiException.badRequest("Invalid deployment ID");
        }
        IntegrationDeploymentRecord record = deploymentStore.findByDeploymentId(principal.tenantId(), deploymentId)
                .orElseThrow(() -> ApiException.notFound("Integration deployment"));
        return IntegrationDeploymentStatusView.from(record);
    }

    /**
     * Explicitly reconciles one UNKNOWN deployment against the exact persisted provider/runtime
     * instance. This privileged operation performs provider inspection and may advance durable
     * lifecycle state; it never redeploys, reattaches, or invokes integration routes.
     */
    @POST
    @Path("/deployments/{deploymentId}/reconcile")
    public Response reconcileDeployment(@PathParam("deploymentId") String deploymentId) {
        Principal principal = principals.current();
        if (!principal.can(Permission.INTEGRATION_RECONCILE)) {
            throw ApiException.forbidden(Permission.INTEGRATION_RECONCILE);
        }
        if (deploymentId == null || deploymentId.isBlank() || deploymentId.length() > 128) {
            throw ApiException.badRequest("Invalid deployment ID");
        }

        IntegrationDeploymentReconciliationService reconciliation =
                new IntegrationDeploymentReconciliationService(deploymentStore);
        IntegrationDeploymentReconciliationService.Result result = reconciliation.reconcile(
                principal.tenantId(), deploymentId, runtimeProviderId, runtimes::runtime);

        IntegrationDeploymentReconciliationView view = IntegrationDeploymentReconciliationView.from(result);
        Response.Status status = switch (result.outcome()) {
            case RECONCILED_DEPLOYING, RECONCILED_ACTIVE, RECONCILED_STOPPING, RECONCILED_STOPPED ->
                    Response.Status.OK;
            case DEPLOYMENT_NOT_FOUND_FOR_TENANT -> Response.Status.NOT_FOUND;
            case RUNTIME_UNAVAILABLE, INSPECTION_UNSUPPORTED -> Response.Status.SERVICE_UNAVAILABLE;
            default -> Response.Status.CONFLICT;
        };
        return Response.status(status).entity(view).build();
    }
}
