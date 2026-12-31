package tech.kayys.wayang.api.integration;

import java.util.Objects;
import java.util.function.Supplier;

import tech.kayys.wayang.integration.spi.runtime.DeploymentInspection;
import tech.kayys.wayang.integration.spi.runtime.DeploymentInspectionKind;
import tech.kayys.wayang.integration.spi.runtime.IntegrationRuntime;
import tech.kayys.wayang.integration.spi.runtime.RuntimeDescriptor;

/**
 * Performs a read-only provider inspection for a durable deployment.
 *
 * <p>This class deliberately does not mutate the deployment store. A caller must first
 * obtain the record through a tenant-scoped lookup and supply the runtime selected for
 * the record's provider. An observation is accepted only when provider and concrete
 * runtime-instance ownership match the durable record.
 */
public final class ProviderAwareIntegrationDeploymentInspector {

    public Result inspect(
            IntegrationDeploymentRecord record,
            String selectedProviderId,
            Supplier<? extends IntegrationRuntime> runtimeSupplier) {
        Objects.requireNonNull(record, "record");
        requireText(selectedProviderId, "selectedProviderId");
        Objects.requireNonNull(runtimeSupplier, "runtimeSupplier");

        if (record.state() != IntegrationDeploymentState.UNKNOWN) {
            return Result.of(Outcome.NOT_UNKNOWN);
        }
        if (!record.runtimeProviderId().equals(selectedProviderId)) {
            return Result.of(Outcome.PROVIDER_MISMATCH);
        }
        if (record.runtimeInstanceId() == null) {
            return Result.of(Outcome.LEGACY_INSTANCE_UNBOUND);
        }
        if (record.runtimeDeploymentId() == null) {
            return Result.of(Outcome.RUNTIME_DEPLOYMENT_ID_MISSING);
        }

        final IntegrationRuntime runtime;
        final RuntimeDescriptor descriptor;
        try {
            runtime = Objects.requireNonNull(runtimeSupplier.get(), "runtimeSupplier returned null");
            descriptor = Objects.requireNonNull(runtime.descriptor(), "runtime descriptor must not be null");
        } catch (RuntimeException unavailable) {
            return Result.of(Outcome.RUNTIME_UNAVAILABLE);
        }

        if (!record.runtimeInstanceId().equals(descriptor.instanceId())) {
            return Result.of(Outcome.RUNTIME_INSTANCE_MISMATCH);
        }

        final DeploymentInspection observation;
        try {
            observation = Objects.requireNonNull(
                    runtime.inspectDeployment(record.runtimeDeploymentId()),
                    "runtime returned null inspection");
        } catch (RuntimeException unavailable) {
            return Result.of(Outcome.RUNTIME_UNAVAILABLE);
        }

        return switch (observation.kind()) {
            case PRESENT -> Result.observed(Outcome.PRESENT_ON_MATCHED_INSTANCE, observation);
            case NOT_FOUND -> Result.observed(Outcome.NOT_FOUND_ON_MATCHED_INSTANCE, observation);
            case UNSUPPORTED -> Result.observed(Outcome.INSPECTION_UNSUPPORTED, observation);
        };
    }

    private static String requireText(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value;
    }

    public enum Outcome {
        NOT_UNKNOWN,
        PROVIDER_MISMATCH,
        LEGACY_INSTANCE_UNBOUND,
        RUNTIME_DEPLOYMENT_ID_MISSING,
        RUNTIME_INSTANCE_MISMATCH,
        RUNTIME_UNAVAILABLE,
        INSPECTION_UNSUPPORTED,
        PRESENT_ON_MATCHED_INSTANCE,
        NOT_FOUND_ON_MATCHED_INSTANCE
    }

    public record Result(Outcome outcome, DeploymentInspection observation) {
        public Result {
            Objects.requireNonNull(outcome, "outcome");
            boolean hasObservation = outcome == Outcome.INSPECTION_UNSUPPORTED
                    || outcome == Outcome.PRESENT_ON_MATCHED_INSTANCE
                    || outcome == Outcome.NOT_FOUND_ON_MATCHED_INSTANCE;
            if (hasObservation != (observation != null)) {
                throw new IllegalArgumentException("observation must be present only for provider inspection outcomes");
            }
            if (observation != null) {
                DeploymentInspectionKind expected = switch (outcome) {
                    case INSPECTION_UNSUPPORTED -> DeploymentInspectionKind.UNSUPPORTED;
                    case PRESENT_ON_MATCHED_INSTANCE -> DeploymentInspectionKind.PRESENT;
                    case NOT_FOUND_ON_MATCHED_INSTANCE -> DeploymentInspectionKind.NOT_FOUND;
                    default -> throw new IllegalArgumentException("unexpected observation");
                };
                if (observation.kind() != expected) {
                    throw new IllegalArgumentException("observation kind does not match outcome");
                }
            }
        }

        private static Result of(Outcome outcome) {
            return new Result(outcome, null);
        }

        private static Result observed(Outcome outcome, DeploymentInspection observation) {
            return new Result(outcome, observation);
        }
    }
}
