package tech.kayys.wayang.rest;

import java.time.Instant;
import java.util.Objects;

import tech.kayys.wayang.api.integration.IntegrationDeploymentRecord;
import tech.kayys.wayang.api.integration.IntegrationDeploymentState;

/**
 * Deliberately narrow public projection of a durable integration deployment.
 * Definition content, tenant identifiers, digests and provider/runtime handles remain private.
 */
public record IntegrationDeploymentStatusView(
        String deploymentId,
        String integrationId,
        String integrationVersion,
        int schemaVersion,
        IntegrationDeploymentState state,
        long revision,
        Instant createdAt,
        Instant updatedAt) {

    public IntegrationDeploymentStatusView {
        Objects.requireNonNull(deploymentId, "deploymentId");
        Objects.requireNonNull(integrationId, "integrationId");
        Objects.requireNonNull(integrationVersion, "integrationVersion");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
    }

    static IntegrationDeploymentStatusView from(IntegrationDeploymentRecord record) {
        Objects.requireNonNull(record, "record");
        return new IntegrationDeploymentStatusView(
                record.deploymentId(),
                record.integrationId(),
                record.integrationVersion(),
                record.schemaVersion(),
                record.state(),
                record.revision(),
                record.createdAt(),
                record.updatedAt());
    }
}
