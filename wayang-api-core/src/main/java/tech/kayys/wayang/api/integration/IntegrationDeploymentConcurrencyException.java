package tech.kayys.wayang.api.integration;

/** Raised when an optimistic revision is stale or a lifecycle transition is invalid. */
public final class IntegrationDeploymentConcurrencyException extends RuntimeException {
    public IntegrationDeploymentConcurrencyException(String message) {
        super(message);
    }
}
