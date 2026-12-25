package tech.kayys.wayang.store.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import javax.sql.DataSource;

import tech.kayys.wayang.rag.KnowledgeSchemaApprovalPolicy;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalPolicyVersion;
import tech.kayys.wayang.rag.RagException;
import tech.kayys.wayang.rag.TenantKnowledgeSchemaApprovalPolicyStore;

/** PostgreSQL tenant policy registry; revision creation and active-pointer changes are atomic. */
public final class JdbcTenantKnowledgeSchemaApprovalPolicyStore implements TenantKnowledgeSchemaApprovalPolicyStore {
    private final DataSource dataSource;

    public JdbcTenantKnowledgeSchemaApprovalPolicyStore(DataSource dataSource) {
        this.dataSource = java.util.Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public KnowledgeSchemaApprovalPolicyVersion activeOrCreateDefault(String tenantId,
            KnowledgeSchemaApprovalPolicy defaults, String actor, Instant at) {
        String tenant = required(tenantId, "tenantId", 200);
        if (defaults == null || at == null) throw new RagException("default policy and time are required");
        String by = required(actor, "actor", 200);
        return transaction(connection -> {
            lockTenant(connection, tenant);
            Integer activeVersion = activeVersion(connection, tenant);
            if (activeVersion == null) {
                KnowledgeSchemaApprovalPolicyVersion initial = new KnowledgeSchemaApprovalPolicyVersion(
                        tenant, 1, defaults.requiredApprovals(), defaults.maximumRequestLifetime().toSeconds(),
                        Set.of(), by, "Initial tenant approval policy", at);
                insertRevision(connection, initial);
                activate(connection, initial, by, "Initial tenant approval policy", at, 1);
                return initial;
            }
            return find(connection, tenant, activeVersion)
                    .orElseThrow(() -> new SQLException("active tenant approval policy is missing"));
        });
    }

    @Override
    public KnowledgeSchemaApprovalPolicyVersion createNext(String tenantId, KnowledgeSchemaApprovalPolicy policy,
            Set<String> eligibleApprovers, String actor, String reason, Instant at, long expectedGeneration) {
        String tenant = required(tenantId, "tenantId", 200);
        String by = required(actor, "actor", 200);
        String why = required(reason, "reason", 1000);
        if (policy == null || at == null) throw new RagException("approval policy and time are required");
        return transaction(connection -> {
            lockTenant(connection, tenant);
            long currentGeneration = generation(connection, tenant);
            if (expectedGeneration != currentGeneration) {
                throw new RagException("approval policy generation is stale; reload tenant policy state and retry");
            }
            int next = maxVersion(connection, tenant) + 1;
            KnowledgeSchemaApprovalPolicyVersion revision = new KnowledgeSchemaApprovalPolicyVersion(tenant, next,
                    policy.requiredApprovals(), policy.maximumRequestLifetime().toSeconds(), eligibleApprovers,
                    by, why, at);
            insertRevision(connection, revision);
            activate(connection, revision, by, why, at, next);
            return revision;
        });
    }

    @Override
    public tech.kayys.wayang.rag.KnowledgeSchemaApprovalPolicyState state(String tenantId) {
        String tenant = required(tenantId, "tenantId", 200);
        try (Connection connection = dataSource.getConnection()) {
            Integer version = activeVersion(connection, tenant);
            long generation = generation(connection, tenant);
            KnowledgeSchemaApprovalPolicyVersion policy = version == null ? null
                    : find(connection, tenant, version).orElseThrow(
                            () -> new SQLException("active tenant approval policy is missing"));
            return new tech.kayys.wayang.rag.KnowledgeSchemaApprovalPolicyState(tenant, generation, policy);
        } catch (SQLException e) {
            throw failure("tenant approval policy state lookup failed", e);
        }
    }

    @Override
    public Optional<KnowledgeSchemaApprovalPolicyVersion> active(String tenantId) {
        String tenant = required(tenantId, "tenantId", 200);
        try (Connection connection = dataSource.getConnection()) {
            Integer version = activeVersion(connection, tenant);
            return version == null ? Optional.empty() : find(connection, tenant, version);
        } catch (SQLException e) {
            throw failure("tenant approval policy lookup failed", e);
        }
    }

    @Override
    public Optional<KnowledgeSchemaApprovalPolicyVersion> find(String tenantId, int version) {
        String tenant = required(tenantId, "tenantId", 200);
        if (version < 1) return Optional.empty();
        try (Connection connection = dataSource.getConnection()) {
            return find(connection, tenant, version);
        } catch (SQLException e) {
            throw failure("tenant approval policy version lookup failed", e);
        }
    }

    @Override
    public List<KnowledgeSchemaApprovalPolicyVersion> history(String tenantId, int limit) {
        String tenant = required(tenantId, "tenantId", 200);
        if (limit < 1 || limit > 500) throw new RagException("policy history limit must be between 1 and 500");
        String sql = "SELECT policy_version FROM wayang_kg_schema_approval_policy_version "
                + "WHERE tenant_id = ? ORDER BY policy_version DESC LIMIT ?";
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenant);
            statement.setInt(2, limit);
            List<Integer> versions = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) versions.add(rows.getInt(1));
            }
            List<KnowledgeSchemaApprovalPolicyVersion> result = new ArrayList<>();
            for (int version : versions) result.add(find(connection, tenant, version)
                    .orElseThrow(() -> new SQLException("policy revision disappeared while listing")));
            return List.copyOf(result);
        } catch (SQLException e) {
            throw failure("tenant approval policy history lookup failed", e);
        }
    }

    private static void lockTenant(Connection connection, String tenant) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO wayang_kg_schema_approval_policy_state (tenant_id, active_version, generation) "
                + "VALUES (?, NULL, 0) ON CONFLICT (tenant_id) DO NOTHING")) {
            insert.setString(1, tenant);
            insert.executeUpdate();
        }
        try (PreparedStatement lock = connection.prepareStatement(
                "SELECT tenant_id FROM wayang_kg_schema_approval_policy_state WHERE tenant_id = ? FOR UPDATE")) {
            lock.setString(1, tenant);
            try (ResultSet rows = lock.executeQuery()) {
                if (!rows.next()) throw new SQLException("tenant policy state row missing after lock");
            }
        }
    }

    private static Integer activeVersion(Connection connection, String tenant) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT active_version FROM wayang_kg_schema_approval_policy_state WHERE tenant_id = ?")) {
            statement.setString(1, tenant);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) return null;
                int version = rows.getInt(1);
                return rows.wasNull() ? null : version;
            }
        }
    }

    private static long generation(Connection connection, String tenant) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT generation FROM wayang_kg_schema_approval_policy_state WHERE tenant_id = ?")) {
            statement.setString(1, tenant);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? rows.getLong(1) : 0L;
            }
        }
    }

    private static int maxVersion(Connection connection, String tenant) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COALESCE(MAX(policy_version), 0) FROM wayang_kg_schema_approval_policy_version WHERE tenant_id = ?")) {
            statement.setString(1, tenant);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }

    private static void insertRevision(Connection connection, KnowledgeSchemaApprovalPolicyVersion policy)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO wayang_kg_schema_approval_policy_version "
                + "(tenant_id, policy_version, required_approvals, maximum_lifetime_seconds, policy_digest, "
                + "created_by, reason, created_at_ms) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, policy.tenantId());
            statement.setInt(2, policy.version());
            statement.setInt(3, policy.requiredApprovals());
            statement.setLong(4, policy.maximumRequestLifetimeSeconds());
            statement.setString(5, policy.digest());
            statement.setString(6, policy.createdBy());
            statement.setString(7, policy.reason());
            statement.setLong(8, policy.createdAt().toEpochMilli());
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO wayang_kg_schema_approval_policy_approver (tenant_id, policy_version, actor) VALUES (?, ?, ?)")) {
            for (String approver : policy.eligibleApprovers()) {
                statement.setString(1, policy.tenantId());
                statement.setInt(2, policy.version());
                statement.setString(3, approver);
                statement.addBatch();
            }
            statement.executeBatch();
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO wayang_kg_schema_approval_policy_event "
                + "(tenant_id, policy_version, event_type, actor, reason, occurred_at_ms, resulting_generation) "
                + "VALUES (?, ?, 'CREATED', ?, ?, ?, NULL)")) {
            statement.setString(1, policy.tenantId());
            statement.setInt(2, policy.version());
            statement.setString(3, policy.createdBy());
            statement.setString(4, policy.reason());
            statement.setLong(5, policy.createdAt().toEpochMilli());
            statement.executeUpdate();
        }
    }

    private static void activate(Connection connection, KnowledgeSchemaApprovalPolicyVersion policy,
            String actor, String reason, Instant at, int version) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE wayang_kg_schema_approval_policy_state SET active_version = ?, generation = generation + 1 "
                + "WHERE tenant_id = ?")) {
            statement.setInt(1, version);
            statement.setString(2, policy.tenantId());
            if (statement.executeUpdate() != 1) throw new SQLException("tenant policy state disappeared");
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO wayang_kg_schema_approval_policy_event "
                + "(tenant_id, policy_version, event_type, actor, reason, occurred_at_ms, resulting_generation) "
                + "SELECT ?, ?, 'ACTIVATED', ?, ?, ?, generation FROM wayang_kg_schema_approval_policy_state WHERE tenant_id = ?")) {
            statement.setString(1, policy.tenantId());
            statement.setInt(2, version);
            statement.setString(3, actor);
            statement.setString(4, reason);
            statement.setLong(5, at.toEpochMilli());
            statement.setString(6, policy.tenantId());
            statement.executeUpdate();
        }
    }

    private static Optional<KnowledgeSchemaApprovalPolicyVersion> find(Connection connection, String tenant, int version)
            throws SQLException {
        int quorum;
        long lifetime;
        String actor;
        String reason;
        String storedDigest;
        long createdAt;
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT required_approvals, maximum_lifetime_seconds, policy_digest, created_by, reason, created_at_ms "
                + "FROM wayang_kg_schema_approval_policy_version WHERE tenant_id = ? AND policy_version = ?")) {
            statement.setString(1, tenant);
            statement.setInt(2, version);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) return Optional.empty();
                quorum = rows.getInt("required_approvals");
                lifetime = rows.getLong("maximum_lifetime_seconds");
                storedDigest = rows.getString("policy_digest");
                actor = rows.getString("created_by");
                reason = rows.getString("reason");
                createdAt = rows.getLong("created_at_ms");
            }
        }
        KnowledgeSchemaApprovalPolicyVersion policy = new KnowledgeSchemaApprovalPolicyVersion(tenant, version, quorum, lifetime,
                approvers(connection, tenant, version), actor, reason, Instant.ofEpochMilli(createdAt));
        if (!policy.digest().equals(storedDigest)) throw new RagException("stored tenant approval policy digest is invalid");
        return Optional.of(policy);
    }

    private static Set<String> approvers(Connection connection, String tenant, int version) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT actor FROM wayang_kg_schema_approval_policy_approver "
                + "WHERE tenant_id = ? AND policy_version = ? ORDER BY actor")) {
            statement.setString(1, tenant);
            statement.setInt(2, version);
            try (ResultSet rows = statement.executeQuery()) {
                java.util.LinkedHashSet<String> result = new java.util.LinkedHashSet<>();
                while (rows.next()) result.add(rows.getString(1));
                return Set.copyOf(result);
            }
        }
    }

    private <T> T transaction(SqlWork<T> work) {
        try (Connection connection = dataSource.getConnection()) {
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                T result = work.run(connection);
                connection.commit();
                return result;
            } catch (RuntimeException | SQLException e) {
                try { connection.rollback(); } catch (SQLException rollback) { e.addSuppressed(rollback); }
                if (e instanceof RuntimeException runtime) throw runtime;
                throw failure("tenant approval policy transaction failed", (SQLException) e);
            } finally {
                try { connection.setAutoCommit(autoCommit); } catch (SQLException ignored) { /* connection closes */ }
            }
        } catch (SQLException e) {
            throw failure("tenant approval policy transaction failed", e);
        }
    }

    private static RuntimeException failure(String message, SQLException cause) {
        return new IllegalStateException(message, cause);
    }

    private static String required(String value, String field, int max) {
        if (value == null || value.isBlank() || value.length() > max) throw new RagException(field + " must contain 1.." + max + " characters");
        return value.strip();
    }

    @FunctionalInterface
    private interface SqlWork<T> { T run(Connection connection) throws SQLException; }
}
