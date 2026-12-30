package tech.kayys.wayang.api.integration;

/** Raised when a tenant-scoped immutable deployment identity is reused with different content. */
public final class IntegrationDeploymentConflictException extends RuntimeException {
    public IntegrationDeploymentConflictException(String message) {
        super(message);
    }
}
