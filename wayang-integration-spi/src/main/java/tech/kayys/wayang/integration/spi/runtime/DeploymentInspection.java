package tech.kayys.wayang.integration.spi.runtime;

import java.util.Objects;

/** Engine-neutral result of inspecting one runtime-owned deployment identifier. */
public record DeploymentInspection(DeploymentInspectionKind kind, DeploymentStatus status) {
    public DeploymentInspection {
        Objects.requireNonNull(kind, "kind must not be null");
        if (kind == DeploymentInspectionKind.PRESENT) {
            Objects.requireNonNull(status, "present deployment requires a status");
        } else if (status != null) {
            throw new IllegalArgumentException("status is only valid for a present deployment");
        }
    }

    public static DeploymentInspection present(DeploymentStatus status) {
        return new DeploymentInspection(DeploymentInspectionKind.PRESENT, status);
    }

    public static DeploymentInspection notFound() {
        return new DeploymentInspection(DeploymentInspectionKind.NOT_FOUND, null);
    }

    public static DeploymentInspection unsupported() {
        return new DeploymentInspection(DeploymentInspectionKind.UNSUPPORTED, null);
    }
}
