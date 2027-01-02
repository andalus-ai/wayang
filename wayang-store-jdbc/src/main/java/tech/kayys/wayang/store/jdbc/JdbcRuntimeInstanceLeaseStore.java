package tech.kayys.wayang.store.jdbc;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javax.sql.DataSource;

import tech.kayys.wayang.api.integration.RuntimeInstanceLease;
import tech.kayys.wayang.api.integration.RuntimeInstanceLeaseStore;

/** PostgreSQL lease store with monotonically increasing fencing tokens on every successful takeover. */
public final class JdbcRuntimeInstanceLeaseStore implements RuntimeInstanceLeaseStore {
    private final DataSource dataSource;

    public JdbcRuntimeInstanceLeaseStore(DataSource dataSource) {
        this.dataSource = java.util.Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public Optional<RuntimeInstanceLease> acquire(
            String runtimeInstanceId, String ownerId, Instant now, Instant leaseUntil) {
        validate(runtimeInstanceId, ownerId, now, leaseUntil);
        String sql = """
                INSERT INTO wayang_runtime_instance_lease
                    (runtime_instance_id, owner_id, fencing_token, heartbeat_ms, lease_until_ms)
                VALUES (?, ?, 1, ?, ?)
                ON CONFLICT (runtime_instance_id) DO UPDATE
                   SET owner_id = EXCLUDED.owner_id,
                       fencing_token = wayang_runtime_instance_lease.fencing_token + 1,
                       heartbeat_ms = EXCLUDED.heartbeat_ms,
                       lease_until_ms = EXCLUDED.lease_until_ms
                 WHERE wayang_runtime_instance_lease.lease_until_ms <= EXCLUDED.heartbeat_ms
                RETURNING runtime_instance_id, owner_id, fencing_token, heartbeat_ms, lease_until_ms
                """;
        try (var connection = dataSource.getConnection(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, runtimeInstanceId);
            statement.setString(2, ownerId);
            statement.setLong(3, now.toEpochMilli());
            statement.setLong(4, leaseUntil.toEpochMilli());
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(read(result)) : Optional.empty();
            }
        } catch (SQLException failure) {
            throw failure("acquire runtime instance lease", failure);
        }
    }

    @Override
    public Optional<RuntimeInstanceLease> renew(RuntimeInstanceLease lease, Instant now, Instant leaseUntil) {
        java.util.Objects.requireNonNull(lease, "lease");
        validate(lease.runtimeInstanceId(), lease.ownerId(), now, leaseUntil);
        String sql = """
                UPDATE wayang_runtime_instance_lease
                   SET heartbeat_ms = ?, lease_until_ms = ?
                 WHERE runtime_instance_id = ? AND owner_id = ? AND fencing_token = ?
                   AND lease_until_ms > ? AND heartbeat_ms <= ?
                RETURNING runtime_instance_id, owner_id, fencing_token, heartbeat_ms, lease_until_ms
                """;
        try (var connection = dataSource.getConnection(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, now.toEpochMilli());
            statement.setLong(2, leaseUntil.toEpochMilli());
            statement.setString(3, lease.runtimeInstanceId());
            statement.setString(4, lease.ownerId());
            statement.setLong(5, lease.fencingToken());
            statement.setLong(6, now.toEpochMilli());
            statement.setLong(7, now.toEpochMilli());
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(read(result)) : Optional.empty();
            }
        } catch (SQLException failure) {
            throw failure("renew runtime instance lease", failure);
        }
    }

    @Override
    public boolean release(RuntimeInstanceLease lease, Instant now) {
        java.util.Objects.requireNonNull(lease, "lease");
        java.util.Objects.requireNonNull(now, "now");
        String sql = """
                UPDATE wayang_runtime_instance_lease
                   SET heartbeat_ms = ?, lease_until_ms = ?
                 WHERE runtime_instance_id = ? AND owner_id = ? AND fencing_token = ?
                   AND lease_until_ms > ? AND heartbeat_ms < ?
                """;
        try (var connection = dataSource.getConnection(); PreparedStatement statement = connection.prepareStatement(sql)) {
            long releasedAt = now.toEpochMilli();
            statement.setLong(1, releasedAt - 1);
            statement.setLong(2, releasedAt);
            statement.setString(3, lease.runtimeInstanceId());
            statement.setString(4, lease.ownerId());
            statement.setLong(5, lease.fencingToken());
            statement.setLong(6, releasedAt);
            statement.setLong(7, releasedAt);
            return statement.executeUpdate() == 1;
        } catch (SQLException failure) {
            throw failure("release runtime instance lease", failure);
        }
    }

    @Override
    public List<RuntimeInstanceLease> findExpired(Instant now) {
        java.util.Objects.requireNonNull(now, "now");
        String sql = """
                SELECT runtime_instance_id, owner_id, fencing_token, heartbeat_ms, lease_until_ms
                  FROM wayang_runtime_instance_lease
                 WHERE lease_until_ms <= ?
                 ORDER BY lease_until_ms, runtime_instance_id
                """;
        try (var connection = dataSource.getConnection(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, now.toEpochMilli());
            try (ResultSet result = statement.executeQuery()) {
                List<RuntimeInstanceLease> leases = new ArrayList<>();
                while (result.next()) leases.add(read(result));
                return List.copyOf(leases);
            }
        } catch (SQLException failure) {
            throw failure("find expired runtime instance leases", failure);
        }
    }

    private static RuntimeInstanceLease read(ResultSet result) throws SQLException {
        return new RuntimeInstanceLease(result.getString("runtime_instance_id"), result.getString("owner_id"),
                result.getLong("fencing_token"), Instant.ofEpochMilli(result.getLong("heartbeat_ms")),
                Instant.ofEpochMilli(result.getLong("lease_until_ms")));
    }

    private static void validate(String runtimeInstanceId, String ownerId, Instant now, Instant leaseUntil) {
        new RuntimeInstanceLease(runtimeInstanceId, ownerId, 1, now, leaseUntil);
    }

    private static IllegalStateException failure(String operation, SQLException cause) {
        return new IllegalStateException("Cannot " + operation + ": " + cause.getMessage(), cause);
    }
}
