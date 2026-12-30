package tech.kayys.wayang.integration.spi.runtime;

import java.util.Optional;
import java.util.concurrent.CompletionStage;

/** Engine-neutral lifecycle boundary for a deployed integration. */
public interface IntegrationRuntime extends AutoCloseable {
    /** Returns the same logical and concrete instance identity for this runtime object's lifetime. */
    RuntimeDescriptor descriptor();
    CompletionStage<DeploymentReceipt> deploy(IntegrationArtifact artifact);
    CompletionStage<Void> undeploy(String deploymentId);
    Optional<DeploymentStatus> status(String deploymentId);

    /**
     * Inspects a runtime-owned deployment identifier without exposing engine types.
     *
     * <p>The default is deliberately unsupported: an empty legacy {@link #status(String)}
     * result is ambiguous and must not be treated as proof that a deployment never existed.
     * Providers may return NOT_FOUND only when they can authoritatively establish absence
     * within the scope they own.
     */
    default DeploymentInspection inspectDeployment(String deploymentId) {
        return DeploymentInspection.unsupported();
    }
    @Override void close();
}
