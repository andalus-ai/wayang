package tech.kayys.wayang.integration.spi.runtime;

import java.time.Instant;
import java.util.Objects;

/** Result returned after a runtime accepts an integration deployment. */
public record DeploymentReceipt(String deploymentId, String integrationId, String integrationVersion, DeploymentStatus status, Instant acceptedAt) {
    public DeploymentReceipt {
        deploymentId = text(deploymentId, "deploymentId");
        integrationId = text(integrationId, "integrationId");
        integrationVersion = text(integrationVersion, "integrationVersion");
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(acceptedAt, "acceptedAt must not be null");
    }
    private static String text(String value, String field) {
        Objects.requireNonNull(value, field + " must not be null");
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value;
    }
}
