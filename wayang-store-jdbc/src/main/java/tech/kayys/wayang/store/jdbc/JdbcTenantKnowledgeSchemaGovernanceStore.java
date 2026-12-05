package tech.kayys.wayang.store.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javax.sql.DataSource;

import tech.kayys.wayang.rag.KnowledgeSchemaActivationState;
import tech.kayys.wayang.rag.KnowledgeSchemaGovernanceEvent;
import tech.kayys.wayang.rag.KnowledgeSchemaGovernanceEvent.Type;
import tech.kayys.wayang.rag.KnowledgeSchemaPublication;
import tech.kayys.wayang.rag.RagException;
import tech.kayys.wayang.rag.TenantKnowledgeSchemaGovernanceStore;

/**
 * PostgreSQL implementation of tenant-scoped knowledge schema governance.
 * Publication, activation pointer changes and their audit events are committed atomically.
 */
public final class JdbcTenantKnowledgeSchemaGovernanceStore implements TenantKnowledgeSchemaGovernanceStore {

    private final DataSource dataSource;

    public JdbcTenantKnowledgeSchemaGovernanceStore(DataSource dataSource) {
        this.dataSource = java.util.Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public void publish(KnowledgeSchemaPublication publication) {
        if (publication == null) throw new RagException("publication is required");
        transaction(connection -> {
            lockScope(connection, publication.tenantId(), publication.schemaId());
            Optional<KnowledgeSchemaPublication> existing = findPublication(connection,
                    publication.tenantId(), publication.schemaId(), publication.version());
            if (existing.isPresent()) {
                if (!existing.get().equals(publication)) {
                    throw new RagException("schema publication is immutable and already exists");
                }
                return null;
            }
            boolean hasPublished = hasPublications(connection, publication.tenantId(), publication.schemaId());
            if (publication.compatibilityBaseVersion() == null) {
                if (hasPublished) {
                    throw new RagException("first publication already exists; an explicit compatibility base is required");
                }
            } else {
                if (publication.version().equals(publication.compatibilityBaseVersion())
                        || findPublication(connection, publication.tenantId(), publication.schemaId(),
                                publication.compatibilityBaseVersion()).isEmpty()) {
                    throw new RagException("compatibility base must already be published in the same tenant and schema");
                }
            }
            // The FK ensures the immutable schema version exists in the tenant registry.
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO wayang_kg_schema_publication "
                    + "(tenant_id, schema_id, schema_version, compatibility_base_version, published_by, reason, published_at_ms) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                statement.setString(1, publication.tenantId());
                statement.setString(2, publication.schemaId());
                statement.setString(3, publication.version());
                if (publication.compatibilityBaseVersion() == null) statement.setNull(4, Types.VARCHAR);
                else statement.setString(4, publication.compatibilityBaseVersion());
                statement.setString(5, publication.publishedBy());
                statement.setString(6, publication.reason());
                statement.setLong(7, publication.publishedAt().toEpochMilli());
                statement.executeUpdate();
            }
            insertEvent(connection, new KnowledgeSchemaGovernanceEvent(publication.tenantId(),
                    publication.schemaId(), Type.PUBLISHED, publication.version(), null, 0,
                    publication.publishedBy(), publication.reason(), publication.publishedAt()));
            return null;
        });
    }

    @Override
    public KnowledgeSchemaActivationState activate(String tenantId, String schemaId, String version,
            long expectedGeneration, String actor, String reason, Instant at) {
        return transition(tenantId, schemaId, version, expectedGeneration, actor, reason, at, true);
    }

    @Override
    public KnowledgeSchemaActivationState deactivate(String tenantId, String schemaId,
            long expectedGeneration, String actor, String reason, Instant at) {
        return transition(tenantId, schemaId, null, expectedGeneration, actor, reason, at, false);
    }

    private KnowledgeSchemaActivationState transition(String tenantId, String schemaId, String version,
            long expectedGeneration, String actor, String reason, Instant at, boolean activate) {
        String tenant = required(tenantId, "tenantId", 200);
        String schema = required(schemaId, "schemaId", 200);
        String by = required(actor, "actor", 200);
        String why = required(reason, "reason", 1000);
        if (at == null) throw new RagException("event time is required");
        if (expectedGeneration < 0) throw new RagException("expected generation cannot be negative");
        String target = activate ? required(version, "version", 100) : null;
        return transaction(connection -> {
            lockScope(connection, tenant, schema);
            KnowledgeSchemaActivationState current = readState(connection, tenant, schema);
            if (current.generation() != expectedGeneration) {
                throw new RagException("schema activation changed concurrently; refresh and retry");
            }
            if (activate && findPublication(connection, tenant, schema, target).isEmpty()) {
                throw new RagException("only a published schema version can be activated");
            }
            if (activate && target.equals(current.activeVersion())) return current;
            if (!activate && current.activeVersion() == null) return current;

            long nextGeneration = current.generation() + 1;
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE wayang_kg_schema_governance_scope SET active_version = ?, generation = ? "
                    + "WHERE tenant_id = ? AND schema_id = ? AND generation = ?")) {
                if (target == null) statement.setNull(1, Types.VARCHAR);
                else statement.setString(1, target);
                statement.setLong(2, nextGeneration);
                statement.setString(3, tenant);
                statement.setString(4, schema);
                statement.setLong(5, expectedGeneration);
                if (statement.executeUpdate() != 1) {
                    throw new RagException("schema activation changed concurrently; refresh and retry");
                }
            }
            insertEvent(connection, new KnowledgeSchemaGovernanceEvent(tenant, schema,
                    activate ? Type.ACTIVATED : Type.DEACTIVATED, target, current.activeVersion(),
                    nextGeneration, by, why, at));
            return new KnowledgeSchemaActivationState(target, nextGeneration);
        });
    }

    @Override
    public Optional<KnowledgeSchemaPublication> publication(String tenantId, String schemaId, String version) {
        String tenant = required(tenantId, "tenantId", 200);
        String schema = required(schemaId, "schemaId", 200);
        String revision = required(version, "version", 100);
        try (Connection connection = dataSource.getConnection()) {
            return findPublication(connection, tenant, schema, revision);
        } catch (SQLException e) {
            throw failure("knowledge schema publication lookup failed", e);
        }
    }

    @Override
    public List<KnowledgeSchemaPublication> publications(String tenantId, String schemaId) {
        String tenant = required(tenantId, "tenantId", 200);
        String schema = required(schemaId, "schemaId", 200);
        String sql = "SELECT schema_version, compatibility_base_version, published_by, reason, published_at_ms "
                + "FROM wayang_kg_schema_publication WHERE tenant_id = ? AND schema_id = ? "
                + "ORDER BY published_at_ms, schema_version";
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenant);
            statement.setString(2, schema);
            List<KnowledgeSchemaPublication> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) result.add(publication(tenant, schema, rows));
            }
            return List.copyOf(result);
        } catch (SQLException e) {
            throw failure("knowledge schema publication listing failed", e);
        }
    }

    @Override
    public KnowledgeSchemaActivationState activationState(String tenantId, String schemaId) {
        String tenant = required(tenantId, "tenantId", 200);
        String schema = required(schemaId, "schemaId", 200);
        try (Connection connection = dataSource.getConnection()) {
            ensureScope(connection, tenant, schema);
            return readState(connection, tenant, schema);
        } catch (SQLException e) {
            throw failure("knowledge schema activation lookup failed", e);
        }
    }

    @Override
    public List<KnowledgeSchemaGovernanceEvent> history(String tenantId, String schemaId, int limit) {
        String tenant = required(tenantId, "tenantId", 200);
        String schema = required(schemaId, "schemaId", 200);
        if (limit < 1 || limit > 500) throw new RagException("history limit must be between 1 and 500");
        String sql = "SELECT event_type, schema_version, previous_version, generation, actor, reason, occurred_at_ms "
                + "FROM wayang_kg_schema_governance_event WHERE tenant_id = ? AND schema_id = ? "
                + "ORDER BY event_id DESC LIMIT ?";
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenant);
            statement.setString(2, schema);
            statement.setInt(3, limit);
            List<KnowledgeSchemaGovernanceEvent> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    String type = rows.getString("event_type");
                    result.add(new KnowledgeSchemaGovernanceEvent(tenant, schema, Type.valueOf(type),
                            rows.getString("schema_version"), rows.getString("previous_version"),
                            rows.getLong("generation"), rows.getString("actor"), rows.getString("reason"),
                            Instant.ofEpochMilli(rows.getLong("occurred_at_ms"))));
                }
            }
            return List.copyOf(result);
        } catch (SQLException e) {
            throw failure("knowledge schema governance history lookup failed", e);
        }
    }

    private static void lockScope(Connection connection, String tenant, String schema) throws SQLException {
        ensureScope(connection, tenant, schema);
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT generation FROM wayang_kg_schema_governance_scope "
                + "WHERE tenant_id = ? AND schema_id = ? FOR UPDATE")) {
            statement.setString(1, tenant);
            statement.setString(2, schema);
            try (ResultSet ignored = statement.executeQuery()) {
                if (!ignored.next()) throw new SQLException("governance scope missing after insert");
            }
        }
    }

    private static void ensureScope(Connection connection, String tenant, String schema) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO wayang_kg_schema_governance_scope (tenant_id, schema_id, active_version, generation) "
                + "VALUES (?, ?, NULL, 0) ON CONFLICT (tenant_id, schema_id) DO NOTHING")) {
            statement.setString(1, tenant);
            statement.setString(2, schema);
            statement.executeUpdate();
        }
    }

    private static boolean hasPublications(Connection connection, String tenant, String schema) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM wayang_kg_schema_publication WHERE tenant_id = ? AND schema_id = ? LIMIT 1")) {
            statement.setString(1, tenant);
            statement.setString(2, schema);
            try (ResultSet rows = statement.executeQuery()) { return rows.next(); }
        }
    }

    private static Optional<KnowledgeSchemaPublication> findPublication(Connection connection,
            String tenant, String schema, String version) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT schema_version, compatibility_base_version, published_by, reason, published_at_ms "
                + "FROM wayang_kg_schema_publication WHERE tenant_id = ? AND schema_id = ? AND schema_version = ?")) {
            statement.setString(1, tenant);
            statement.setString(2, schema);
            statement.setString(3, version);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? Optional.of(publication(tenant, schema, rows)) : Optional.empty();
            }
        }
    }

    private static KnowledgeSchemaPublication publication(String tenant, String schema, ResultSet rows)
            throws SQLException {
        return new KnowledgeSchemaPublication(tenant, schema, rows.getString("schema_version"),
                rows.getString("compatibility_base_version"), rows.getString("published_by"),
                rows.getString("reason"), Instant.ofEpochMilli(rows.getLong("published_at_ms")));
    }

    private static KnowledgeSchemaActivationState readState(Connection connection, String tenant, String schema)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT active_version, generation FROM wayang_kg_schema_governance_scope "
                + "WHERE tenant_id = ? AND schema_id = ?")) {
            statement.setString(1, tenant);
            statement.setString(2, schema);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) return KnowledgeSchemaActivationState.empty();
                return new KnowledgeSchemaActivationState(rows.getString("active_version"), rows.getLong("generation"));
            }
        }
    }

    private static void insertEvent(Connection connection, KnowledgeSchemaGovernanceEvent event) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO wayang_kg_schema_governance_event "
                + "(tenant_id, schema_id, event_type, schema_version, previous_version, generation, actor, reason, occurred_at_ms) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, event.tenantId());
            statement.setString(2, event.schemaId());
            statement.setString(3, event.type().name());
            if (event.version() == null) statement.setNull(4, Types.VARCHAR);
            else statement.setString(4, event.version());
            if (event.previousVersion() == null) statement.setNull(5, Types.VARCHAR);
            else statement.setString(5, event.previousVersion());
            statement.setLong(6, event.generation());
            statement.setString(7, event.actor());
            statement.setString(8, event.reason());
            statement.setLong(9, event.occurredAt().toEpochMilli());
            statement.executeUpdate();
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
                throw failure("knowledge schema governance transaction failed", (SQLException) e);
            } finally {
                try { connection.setAutoCommit(autoCommit); } catch (SQLException ignored) { /* closing connection */ }
            }
        } catch (SQLException e) {
            throw failure("knowledge schema governance transaction failed", e);
        }
    }

    private static RuntimeException failure(String message, SQLException cause) {
        return new IllegalStateException(message, cause);
    }

    private static String required(String value, String field, int max) {
        if (value == null || value.isBlank() || value.length() > max) {
            throw new RagException(field + " must contain 1.." + max + " characters");
        }
        return value.strip();
    }

    @FunctionalInterface
    private interface SqlWork<T> { T run(Connection connection) throws SQLException; }
}
