package tech.kayys.wayang.integration.spi.runtime;

import java.util.Optional;
import java.util.concurrent.CompletionStage;

/** Engine-neutral lifecycle boundary for a deployed integration. */
public interface IntegrationRuntime extends AutoCloseable {
    RuntimeDescriptor descriptor();
    CompletionStage<DeploymentReceipt> deploy(IntegrationArtifact artifact);
    CompletionStage<Void> undeploy(String deploymentId);
    Optional<DeploymentStatus> status(String deploymentId);
    @Override void close();
}
