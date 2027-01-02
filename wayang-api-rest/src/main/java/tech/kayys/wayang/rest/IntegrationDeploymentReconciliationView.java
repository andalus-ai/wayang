package tech.kayys.wayang.rest;

import java.util.Objects;
import tech.kayys.wayang.api.integration.IntegrationDeploymentReconciliationService;
import tech.kayys.wayang.api.integration.IntegrationDeploymentState;

/** Safe HTTP projection of an explicit provider-observation reconciliation attempt. */
public record IntegrationDeploymentReconciliationView(
        IntegrationDeploymentReconciliationService.Outcome outcome,
        boolean reconciled,
        IntegrationDeploymentState state,
        Long revision) {
    public IntegrationDeploymentReconciliationView {
        Objects.requireNonNull(outcome, "outcome");
        if (reconciled != (state != null && revision != null)) {
            throw new IllegalArgumentException("state and revision are present only after reconciliation");
        }
    }
    static IntegrationDeploymentReconciliationView from(IntegrationDeploymentReconciliationService.Result result) {
        Objects.requireNonNull(result, "result");
        return new IntegrationDeploymentReconciliationView(result.outcome(), result.updatedRecord() != null,
                result.updatedRecord() == null ? null : result.updatedRecord().state(),
                result.updatedRecord() == null ? null : result.updatedRecord().revision());
    }
}
