package tech.kayys.wayang.api.integration;

/** Durable application-level state; deliberately independent of any integration engine. */
public enum IntegrationDeploymentState {
    RESERVED, DEPLOYING, ACTIVE, FAILED, UNKNOWN, STOPPING, STOPPED
}
