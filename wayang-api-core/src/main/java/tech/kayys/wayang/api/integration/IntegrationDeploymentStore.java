package tech.kayys.wayang.api.integration;

import java.time.Instant;
import java.util.Optional;

/**
 * Persistence boundary for tenant-scoped Integration IR deployment ownership.
 *
 * <p>Implementations must make reserve and transition atomic. Production implementations
 * must enforce the identity constraints in the database; the bundled in-memory store is
 * only a deterministic single-process implementation for tests and embedded use.
 */
public interface IntegrationDeploymentStore {

    /** Atomically reserves (tenant, integration, version); an identical digest, schema version, canonical document, and runtime provider replay returns the original record. */
    Reservation reserve(IntegrationDeploymentRecord proposed);

    Optional<IntegrationDeploymentRecord> findByIdentity(String tenantId, String integrationId, String integrationVersion);

    /** Lookup is always tenant-scoped; an ID belonging to another tenant is indistinguishable from missing. */
    Optional<IntegrationDeploymentRecord> findByDeploymentId(String tenantId, String deploymentId);

    /** Atomically invalidates process-bound records last updated before process startup. */
    int markUnreconciledAsUnknown(Instant processStartedAt, Instant reconciledAt, String reason);

    /**
     * Performs an optimistic, tenant-scoped state transition. The expected revision must match.
     * Null runtimeDeploymentId/runtimeInstanceId/failureReason values preserve existing values,
     * except successful transitions clear a previous failure reason. The concrete runtime instance
     * may only be bound during the initial RESERVED -> DEPLOYING transition.
     */
    IntegrationDeploymentRecord transition(String tenantId, String deploymentId, long expectedRevision,
            IntegrationDeploymentState nextState, String runtimeDeploymentId, String failureReason, Instant updatedAt);

    /**
     * Persists the provider runtime instance that accepted the deployment.
     * Implementations must reject attempts to change an already-bound runtime instance.
     */
    default IntegrationDeploymentRecord transition(String tenantId, String deploymentId, long expectedRevision,
            IntegrationDeploymentState nextState, String runtimeDeploymentId, String runtimeInstanceId,
            String failureReason, Instant updatedAt) {
        throw new UnsupportedOperationException(
                "IntegrationDeploymentStore must persist runtime instance ownership");
    }

    record Reservation(IntegrationDeploymentRecord record, boolean created) {
        public Reservation {
            java.util.Objects.requireNonNull(record, "record");
        }
    }

    /** In-memory reference implementation; not suitable for multi-replica production deployments. */
    final class InMemory implements IntegrationDeploymentStore {
        private record IdentityKey(String tenantId, String integrationId, String integrationVersion) { }
        private record DeploymentKey(String tenantId, String deploymentId) { }

        private final java.util.Map<IdentityKey, IntegrationDeploymentRecord> identities = new java.util.HashMap<>();
        private final java.util.Map<DeploymentKey, IntegrationDeploymentRecord> deployments = new java.util.HashMap<>();

        @Override
        public synchronized Reservation reserve(IntegrationDeploymentRecord proposed) {
            java.util.Objects.requireNonNull(proposed, "proposed");
            if (proposed.state() != IntegrationDeploymentState.RESERVED || proposed.revision() != 1
                    || proposed.runtimeInstanceId() != null || proposed.runtimeDeploymentId() != null || proposed.failureReason() != null) {
                throw new IllegalArgumentException("A new deployment must start RESERVED at revision 1 without runtime identity or failure");
            }
            IdentityKey identity = new IdentityKey(proposed.tenantId(), proposed.integrationId(), proposed.integrationVersion());
            IntegrationDeploymentRecord existing = identities.get(identity);
            if (existing != null) {
                if (!sameReservation(existing, proposed)) {
                    throw new IntegrationDeploymentConflictException("Integration version already reserved with different content");
                }
                return new Reservation(existing, false);
            }
            DeploymentKey deployment = new DeploymentKey(proposed.tenantId(), proposed.deploymentId());
            if (deployments.containsKey(deployment)) {
                throw new IntegrationDeploymentConflictException("Deployment ID is already assigned within this tenant");
            }
            identities.put(identity, proposed);
            deployments.put(deployment, proposed);
            return new Reservation(proposed, true);
        }

        private static boolean sameReservation(IntegrationDeploymentRecord existing, IntegrationDeploymentRecord proposed) {
            return existing.definitionDigest().equals(proposed.definitionDigest())
                    && existing.schemaVersion() == proposed.schemaVersion()
                    && existing.canonicalDefinitionJson().equals(proposed.canonicalDefinitionJson())
                    && existing.runtimeProviderId().equals(proposed.runtimeProviderId());
        }

        @Override
        public synchronized Optional<IntegrationDeploymentRecord> findByIdentity(
                String tenantId, String integrationId, String integrationVersion) {
            return Optional.ofNullable(identities.get(new IdentityKey(tenantId, integrationId, integrationVersion)));
        }

        @Override
        public synchronized Optional<IntegrationDeploymentRecord> findByDeploymentId(String tenantId, String deploymentId) {
            return Optional.ofNullable(deployments.get(new DeploymentKey(tenantId, deploymentId)));
        }

        @Override
        public synchronized int markUnreconciledAsUnknown(Instant processStartedAt, Instant reconciledAt, String reason) {
            java.util.Objects.requireNonNull(processStartedAt, "processStartedAt");
            java.util.Objects.requireNonNull(reconciledAt, "reconciledAt");
            if (reason == null || reason.isBlank() || reason.length() > 2048) {
                throw new IllegalArgumentException("reason must contain 1-2048 characters");
            }
            if (reconciledAt.isBefore(processStartedAt)) throw new IllegalArgumentException("reconciledAt must not precede processStartedAt");
            int changed = 0;
            for (var entry : new java.util.ArrayList<>(deployments.entrySet())) {
                IntegrationDeploymentRecord current = entry.getValue();
                boolean processBound = switch (current.state()) {
                    case RESERVED, DEPLOYING, ACTIVE, STOPPING -> true;
                    default -> false;
                };
                if (!processBound || current.updatedAt().toEpochMilli() >= processStartedAt.toEpochMilli()) continue;
                IntegrationDeploymentRecord updated = new IntegrationDeploymentRecord(
                        current.deploymentId(), current.tenantId(), current.integrationId(), current.integrationVersion(),
                        current.schemaVersion(), current.definitionDigest(), current.canonicalDefinitionJson(),
                        current.runtimeProviderId(), current.runtimeInstanceId(), current.runtimeDeploymentId(), IntegrationDeploymentState.UNKNOWN,
                        current.revision() + 1, current.createdAt(), reconciledAt, reason);
                deployments.put(entry.getKey(), updated);
                identities.put(new IdentityKey(current.tenantId(), current.integrationId(), current.integrationVersion()), updated);
                changed++;
            }
            return changed;
        }

        @Override
        public synchronized IntegrationDeploymentRecord transition(String tenantId, String deploymentId,
                long expectedRevision, IntegrationDeploymentState nextState, String runtimeDeploymentId,
                String failureReason, Instant updatedAt) {
            return transition(tenantId, deploymentId, expectedRevision, nextState, runtimeDeploymentId,
                    null, failureReason, updatedAt);
        }

        @Override
        public synchronized IntegrationDeploymentRecord transition(String tenantId, String deploymentId,
                long expectedRevision, IntegrationDeploymentState nextState, String runtimeDeploymentId,
                String runtimeInstanceId, String failureReason, Instant updatedAt) {
            java.util.Objects.requireNonNull(nextState, "nextState");
            java.util.Objects.requireNonNull(updatedAt, "updatedAt");
            DeploymentKey key = new DeploymentKey(tenantId, deploymentId);
            IntegrationDeploymentRecord current = deployments.get(key);
            if (current == null) throw new IntegrationDeploymentConflictException("Deployment not found for tenant");
            if (current.revision() != expectedRevision) {
                throw new IntegrationDeploymentConcurrencyException("Stale deployment revision: expected "
                        + current.revision() + " but received " + expectedRevision);
            }
            if (updatedAt.isBefore(current.updatedAt())) {
                throw new IllegalArgumentException("updatedAt must not move backwards");
            }
            if (!allowed(current.state(), nextState)) {
                throw new IntegrationDeploymentConcurrencyException(
                        "Invalid deployment transition " + current.state() + " -> " + nextState);
            }
            String runtimeId = runtimeDeploymentId == null ? current.runtimeDeploymentId() : runtimeDeploymentId;
            String instanceId = runtimeInstanceId == null ? current.runtimeInstanceId() : runtimeInstanceId;
            if (current.runtimeInstanceId() == null && runtimeInstanceId != null
                    && current.state() != IntegrationDeploymentState.RESERVED) {
                throw new IntegrationDeploymentConcurrencyException(
                        "Runtime instance ownership can only be bound during initial deployment");
            }
            if (current.runtimeInstanceId() != null && runtimeInstanceId != null
                    && !current.runtimeInstanceId().equals(runtimeInstanceId)) {
                throw new IntegrationDeploymentConcurrencyException("Runtime instance ownership cannot be changed");
            }
            String failure = nextState == IntegrationDeploymentState.FAILED || nextState == IntegrationDeploymentState.UNKNOWN
                    ? (failureReason == null ? current.failureReason() : failureReason) : null;
            if (nextState == IntegrationDeploymentState.FAILED && (failure == null || failure.isBlank())) {
                throw new IllegalArgumentException("FAILED transition requires failureReason");
            }
            IntegrationDeploymentRecord updated = new IntegrationDeploymentRecord(
                    current.deploymentId(), current.tenantId(), current.integrationId(), current.integrationVersion(),
                    current.schemaVersion(), current.definitionDigest(), current.canonicalDefinitionJson(),
                    current.runtimeProviderId(), instanceId, runtimeId, nextState, current.revision() + 1,
                    current.createdAt(), updatedAt, failure);
            identities.put(new IdentityKey(tenantId, current.integrationId(), current.integrationVersion()), updated);
            deployments.put(key, updated);
            return updated;
        }

        private static boolean allowed(IntegrationDeploymentState from, IntegrationDeploymentState to) {
            return switch (from) {
                case RESERVED -> to == IntegrationDeploymentState.DEPLOYING
                        || to == IntegrationDeploymentState.FAILED || to == IntegrationDeploymentState.UNKNOWN;
                // A DEPLOYING -> DEPLOYING checkpoint persists the runtime deployment ID
                // returned by an asynchronous provider without falsely marking it ACTIVE.
                case DEPLOYING -> to == IntegrationDeploymentState.DEPLOYING
                        || to == IntegrationDeploymentState.ACTIVE
                        || to == IntegrationDeploymentState.FAILED || to == IntegrationDeploymentState.UNKNOWN;
                case ACTIVE -> to == IntegrationDeploymentState.STOPPING || to == IntegrationDeploymentState.UNKNOWN;
                case STOPPING -> to == IntegrationDeploymentState.STOPPED
                        || to == IntegrationDeploymentState.FAILED || to == IntegrationDeploymentState.UNKNOWN;
                case FAILED -> to == IntegrationDeploymentState.DEPLOYING
                        || to == IntegrationDeploymentState.UNKNOWN;
                case UNKNOWN -> to == IntegrationDeploymentState.DEPLOYING
                        || to == IntegrationDeploymentState.ACTIVE || to == IntegrationDeploymentState.FAILED
                        || to == IntegrationDeploymentState.STOPPING || to == IntegrationDeploymentState.STOPPED;
                case STOPPED -> false;
            };
        }
    }
}
