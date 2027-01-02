package tech.kayys.wayang.store.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Optional;

import javax.sql.DataSource;

import tech.kayys.wayang.api.integration.IntegrationDeploymentConcurrencyException;
import tech.kayys.wayang.api.integration.IntegrationDeploymentConflictException;
import tech.kayys.wayang.api.integration.IntegrationDeploymentRecord;
import tech.kayys.wayang.api.integration.IntegrationDeploymentState;
import tech.kayys.wayang.api.integration.IntegrationDeploymentStore;

/** PostgreSQL-backed durable Integration IR deployment ownership and lifecycle store. */
public final class JdbcIntegrationDeploymentStore implements IntegrationDeploymentStore {

    private static final String COLUMNS = """
            tenant_id, deployment_id, integration_id, integration_version, schema_version,
            definition_digest, canonical_definition_json, runtime_provider_id, runtime_instance_id, runtime_deployment_id,
            state, revision, created_ms, updated_ms, failure_reason
            """;

    private final DataSource dataSource;

    public JdbcIntegrationDeploymentStore(DataSource dataSource) {
        this.dataSource = java.util.Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public Reservation reserve(IntegrationDeploymentRecord proposed) {
        java.util.Objects.requireNonNull(proposed, "proposed");
        if (proposed.state() != IntegrationDeploymentState.RESERVED || proposed.revision() != 1
                || proposed.runtimeInstanceId() != null || proposed.runtimeDeploymentId() != null || proposed.failureReason() != null) {
            throw new IllegalArgumentException("A new deployment must start RESERVED at revision 1 without runtime identity or failure");
        }
        String insert = """
                INSERT INTO wayang_integration_deployment
                    (tenant_id, deployment_id, integration_id, integration_version, schema_version,
                     definition_digest, canonical_definition_json, runtime_provider_id, runtime_instance_id, runtime_deployment_id,
                     state, revision, created_ms, updated_ms, failure_reason)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (tenant_id, integration_id, integration_version) DO NOTHING
                """;
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                int inserted;
                try (PreparedStatement statement = connection.prepareStatement(insert)) {
                    bind(statement, proposed);
                    inserted = statement.executeUpdate();
                }
                if (inserted == 1) {
                    connection.commit();
                    return new Reservation(proposed, true);
                }
                IntegrationDeploymentRecord existing = findByIdentity(connection, proposed.tenantId(),
                        proposed.integrationId(), proposed.integrationVersion())
                        .orElseThrow(() -> new IllegalStateException("Conflicting integration deployment identity disappeared"));
                if (!sameReservation(existing, proposed)) {
                    throw new IntegrationDeploymentConflictException(
                            "Integration version is already reserved with different immutable deployment content or provider");
                }
                connection.commit();
                return new Reservation(existing, false);
            } catch (SQLException | RuntimeException failure) {
                rollback(connection, failure);
                if (failure instanceof RuntimeException runtime) throw runtime;
                if (isUniqueViolation((SQLException) failure)) {
                    throw new IntegrationDeploymentConflictException("Deployment ID is already assigned within this tenant");
                }
                throw failure("reserve", (SQLException) failure);
            }
        } catch (SQLException e) {
            if (isUniqueViolation(e)) {
                throw new IntegrationDeploymentConflictException("Deployment ID is already assigned within this tenant");
            }
            throw failure("reserve", e);
        }
    }

    @Override
    public Optional<IntegrationDeploymentRecord> findByIdentity(
            String tenantId, String integrationId, String integrationVersion) {
        try (Connection connection = dataSource.getConnection()) {
            return findByIdentity(connection, tenantId, integrationId, integrationVersion);
        } catch (SQLException e) {
            throw failure("findByIdentity", e);
        }
    }

    @Override
    public Optional<IntegrationDeploymentRecord> findByDeploymentId(String tenantId, String deploymentId) {
        String sql = "SELECT " + COLUMNS + " FROM wayang_integration_deployment WHERE tenant_id = ? AND deployment_id = ?";
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenantId);
            statement.setString(2, deploymentId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(record(result)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw failure("findByDeploymentId", e);
        }
    }

    @Override
    public int markUnreconciledAsUnknown(Instant processStartedAt, Instant reconciledAt, String reason) {
        java.util.Objects.requireNonNull(processStartedAt, "processStartedAt");
        java.util.Objects.requireNonNull(reconciledAt, "reconciledAt");
        if (reason == null || reason.isBlank() || reason.length() > 2048) {
            throw new IllegalArgumentException("reason must contain 1-2048 characters");
        }
        if (reconciledAt.isBefore(processStartedAt)) {
            throw new IllegalArgumentException("reconciledAt must not precede processStartedAt");
        }
        String sql = """
                UPDATE wayang_integration_deployment
                SET state = 'UNKNOWN', revision = revision + 1, updated_ms = ?, failure_reason = ?
                WHERE state IN ('RESERVED', 'DEPLOYING', 'ACTIVE', 'STOPPING')
                  AND updated_ms < ?
                """;
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, reconciledAt.toEpochMilli());
            statement.setString(2, reason);
            statement.setLong(3, processStartedAt.toEpochMilli());
            return statement.executeUpdate();
        } catch (SQLException e) {
            throw failure("reconcile startup state", e);
        }
    }

    @Override
    public IntegrationDeploymentRecord transition(String tenantId, String deploymentId, long expectedRevision,
            IntegrationDeploymentState nextState, String runtimeDeploymentId, String failureReason, Instant updatedAt) {
        return transition(tenantId, deploymentId, expectedRevision, nextState, runtimeDeploymentId,
                null, failureReason, updatedAt);
    }

    @Override
    public IntegrationDeploymentRecord transition(String tenantId, String deploymentId, long expectedRevision,
            IntegrationDeploymentState nextState, String runtimeDeploymentId, String runtimeInstanceId,
            String failureReason, Instant updatedAt) {
        java.util.Objects.requireNonNull(nextState, "nextState");
        java.util.Objects.requireNonNull(updatedAt, "updatedAt");
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                IntegrationDeploymentRecord current = findByDeploymentId(connection, tenantId, deploymentId)
                        .orElseThrow(() -> new IntegrationDeploymentConflictException("Deployment not found for tenant"));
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
                String update = """
                        UPDATE wayang_integration_deployment
                        SET runtime_instance_id = ?, runtime_deployment_id = ?, state = ?, revision = ?, updated_ms = ?, failure_reason = ?
                        WHERE tenant_id = ? AND deployment_id = ? AND revision = ?
                        """;
                try (PreparedStatement statement = connection.prepareStatement(update)) {
                    statement.setString(1, updated.runtimeInstanceId());
                    statement.setString(2, updated.runtimeDeploymentId());
                    statement.setString(3, updated.state().name());
                    statement.setLong(4, updated.revision());
                    statement.setLong(5, updated.updatedAt().toEpochMilli());
                    statement.setString(6, updated.failureReason());
                    statement.setString(7, tenantId);
                    statement.setString(8, deploymentId);
                    statement.setLong(9, expectedRevision);
                    if (statement.executeUpdate() != 1) {
                        throw new IntegrationDeploymentConcurrencyException("Deployment revision changed during transition");
                    }
                }
                connection.commit();
                return updated;
            } catch (SQLException | RuntimeException failure) {
                rollback(connection, failure);
                if (failure instanceof RuntimeException runtime) throw runtime;
                throw failure("transition", (SQLException) failure);
            }
        } catch (SQLException e) {
            throw failure("transition", e);
        }
    }

    private static Optional<IntegrationDeploymentRecord> findByIdentity(Connection connection,
            String tenantId, String integrationId, String integrationVersion) throws SQLException {
        String sql = "SELECT " + COLUMNS + """
                 FROM wayang_integration_deployment
                 WHERE tenant_id = ? AND integration_id = ? AND integration_version = ?
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenantId);
            statement.setString(2, integrationId);
            statement.setString(3, integrationVersion);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(record(result)) : Optional.empty();
            }
        }
    }

    private static Optional<IntegrationDeploymentRecord> findByDeploymentId(Connection connection,
            String tenantId, String deploymentId) throws SQLException {
        String sql = "SELECT " + COLUMNS + " FROM wayang_integration_deployment WHERE tenant_id = ? AND deployment_id = ? FOR UPDATE";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenantId);
            statement.setString(2, deploymentId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(record(result)) : Optional.empty();
            }
        }
    }

    private static boolean sameReservation(IntegrationDeploymentRecord existing, IntegrationDeploymentRecord proposed) {
        return existing.definitionDigest().equals(proposed.definitionDigest())
                && existing.schemaVersion() == proposed.schemaVersion()
                && existing.canonicalDefinitionJson().equals(proposed.canonicalDefinitionJson())
                && existing.runtimeProviderId().equals(proposed.runtimeProviderId());
    }

    private static void bind(PreparedStatement statement, IntegrationDeploymentRecord record) throws SQLException {
        statement.setString(1, record.tenantId());
        statement.setString(2, record.deploymentId());
        statement.setString(3, record.integrationId());
        statement.setString(4, record.integrationVersion());
        statement.setInt(5, record.schemaVersion());
        statement.setString(6, record.definitionDigest());
        statement.setString(7, record.canonicalDefinitionJson());
        statement.setString(8, record.runtimeProviderId());
        statement.setString(9, record.runtimeInstanceId());
        statement.setString(10, record.runtimeDeploymentId());
        statement.setString(11, record.state().name());
        statement.setLong(12, record.revision());
        statement.setLong(13, record.createdAt().toEpochMilli());
        statement.setLong(14, record.updatedAt().toEpochMilli());
        statement.setString(15, record.failureReason());
    }

    private static IntegrationDeploymentRecord record(ResultSet result) throws SQLException {
        return new IntegrationDeploymentRecord(result.getString("deployment_id"), result.getString("tenant_id"),
                result.getString("integration_id"), result.getString("integration_version"),
                result.getInt("schema_version"), result.getString("definition_digest").trim(),
                result.getString("canonical_definition_json"), result.getString("runtime_provider_id"),
                result.getString("runtime_instance_id"), result.getString("runtime_deployment_id"),
                IntegrationDeploymentState.valueOf(result.getString("state")), result.getLong("revision"),
                Instant.ofEpochMilli(result.getLong("created_ms")), Instant.ofEpochMilli(result.getLong("updated_ms")),
                result.getString("failure_reason"));
    }

    private static boolean allowed(IntegrationDeploymentState from, IntegrationDeploymentState to) {
        return switch (from) {
            case RESERVED -> to == IntegrationDeploymentState.DEPLOYING
                    || to == IntegrationDeploymentState.FAILED || to == IntegrationDeploymentState.UNKNOWN;
            // Persisting a runtime ID is a revisioned checkpoint, not a lifecycle advance.
            case DEPLOYING -> to == IntegrationDeploymentState.DEPLOYING
                    || to == IntegrationDeploymentState.ACTIVE
                    || to == IntegrationDeploymentState.FAILED || to == IntegrationDeploymentState.UNKNOWN;
            case ACTIVE -> to == IntegrationDeploymentState.STOPPING || to == IntegrationDeploymentState.UNKNOWN;
            case STOPPING -> to == IntegrationDeploymentState.STOPPED
                    || to == IntegrationDeploymentState.FAILED || to == IntegrationDeploymentState.UNKNOWN;
            case FAILED -> to == IntegrationDeploymentState.DEPLOYING || to == IntegrationDeploymentState.UNKNOWN;
            case UNKNOWN -> to == IntegrationDeploymentState.DEPLOYING || to == IntegrationDeploymentState.ACTIVE
                    || to == IntegrationDeploymentState.FAILED || to == IntegrationDeploymentState.STOPPING
                    || to == IntegrationDeploymentState.STOPPED;
            case STOPPED -> false;
        };
    }

    private static boolean isUniqueViolation(SQLException failure) {
        return "23505".equals(failure.getSQLState());
    }

    private static void rollback(Connection connection, Throwable failure) {
        try {
            connection.rollback();
        } catch (SQLException rollbackFailure) {
            failure.addSuppressed(rollbackFailure);
        }
    }

    private static IllegalStateException failure(String operation, SQLException cause) {
        return new IllegalStateException("Cannot " + operation + " integration deployment: " + cause.getMessage(), cause);
    }
}
