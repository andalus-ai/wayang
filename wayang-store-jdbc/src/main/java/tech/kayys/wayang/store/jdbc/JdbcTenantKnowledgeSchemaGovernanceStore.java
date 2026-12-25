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
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalDecision;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalEvent;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalRequest;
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
    public void publishApproved(KnowledgeSchemaPublication publication, KnowledgeSchemaApprovalRequest approval) {
        if (publication == null || approval == null) throw new RagException("publication and approval are required");
        transaction(connection -> {
            lockScope(connection, publication.tenantId(), publication.schemaId());
            ApprovalRow request = lockApproval(connection, approval.tenantId(), approval.requestId());
            if (!request.schemaId().equals(publication.schemaId())
                    || !request.schemaVersion().equals(publication.version())
                    || !approval.tenantId().equals(publication.tenantId())) {
                throw new RagException("approval request does not match the exact publication");
            }
            if (!approval.schemaDigest().equals(request.schemaDigest())
                    || !approval.schemaId().equals(request.schemaId())
                    || !approval.schemaVersion().equals(request.schemaVersion())
                    || !approval.requestedBy().equals(request.requestedBy())
                    || approval.requiredApprovals() != request.requiredApprovals()
                    || !approval.tenantId().equals(publication.tenantId())
                    || !approval.status().name().equals(request.status())) {
                throw new RagException("approval snapshot does not match the persisted request");
            }
            List<KnowledgeSchemaApprovalDecision> decisions = approvalDecisions(connection,
                    approval.tenantId(), approval.requestId());
            if (!decisions.equals(approval.decisions())) {
                throw new RagException("approval decisions changed; reload the approval request");
            }
            if (request.status().equals("PUBLISHED")) {
                KnowledgeSchemaPublication existing = findPublication(connection, publication.tenantId(),
                        publication.schemaId(), publication.version()).orElse(null);
                if (existing != null && existing.equals(publication)) return null;
                throw new RagException("approval request has already been consumed");
            }
            if (!request.status().equals("APPROVED")) {
                throw new RagException("approval request must be approved before publication");
            }
            long approvals = decisions.stream()
                    .filter(d -> d.outcome() == KnowledgeSchemaApprovalDecision.Outcome.APPROVE).count();
            if (approvals < request.requiredApprovals()
                    || decisions.stream().anyMatch(d -> d.outcome() != KnowledgeSchemaApprovalDecision.Outcome.APPROVE)) {
                throw new RagException("approval quorum is not satisfied");
            }
            if (request.requestedBy().equals(publication.publishedBy())
                    || decisions.stream().anyMatch(d -> d.actor().equals(publication.publishedBy()))) {
                throw new RagException("requester or approver cannot publish the approved schema");
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT content_sha256 FROM wayang_kg_schema_version "
                    + "WHERE tenant_id = ? AND schema_id = ? AND schema_version = ? FOR SHARE")) {
                statement.setString(1, publication.tenantId());
                statement.setString(2, publication.schemaId());
                statement.setString(3, publication.version());
                try (ResultSet rows = statement.executeQuery()) {
                    if (!rows.next() || !request.schemaDigest().equals(rows.getString(1))) {
                        throw new RagException("approval digest does not match the registered schema content");
                    }
                }
            }
            Optional<KnowledgeSchemaPublication> existing = findPublication(connection,
                    publication.tenantId(), publication.schemaId(), publication.version());
            if (existing.isPresent()) throw new RagException("schema publication is immutable and already exists");
            boolean hasPublished = hasPublications(connection, publication.tenantId(), publication.schemaId());
            if (publication.compatibilityBaseVersion() == null) {
                if (hasPublished) throw new RagException("subsequent publication requires an explicit compatibility base");
            } else if (publication.version().equals(publication.compatibilityBaseVersion())
                    || findPublication(connection, publication.tenantId(), publication.schemaId(),
                            publication.compatibilityBaseVersion()).isEmpty()) {
                throw new RagException("compatibility base must already be published in the same tenant and schema");
            }
            insertPublication(connection, publication);
            updateApprovalStatus(connection, approval.tenantId(), approval.requestId(), "PUBLISHED");
            insertApprovalEvent(connection, new KnowledgeSchemaApprovalEvent(approval.tenantId(),
                    approval.requestId(), KnowledgeSchemaApprovalEvent.Type.PUBLISHED,
                    publication.publishedBy(), publication.reason(), null,
                    KnowledgeSchemaApprovalRequest.Status.PUBLISHED, publication.publishedAt()));
            insertEvent(connection, new KnowledgeSchemaGovernanceEvent(publication.tenantId(),
                    publication.schemaId(), Type.PUBLISHED, publication.version(), null, 0,
                    publication.publishedBy(), publication.reason(), publication.publishedAt()));
            return null;
        });
    }

    private static ApprovalRow lockApproval(Connection connection, String tenant, String requestId)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT schema_id, schema_version, schema_digest, requested_by, required_approvals, status "
                + "FROM wayang_kg_schema_approval_request WHERE tenant_id = ? AND request_id = ? FOR UPDATE")) {
            statement.setString(1, tenant);
            statement.setString(2, requestId);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) throw new RagException("approval request was not found for this tenant");
                return new ApprovalRow(rows.getString("schema_id"), rows.getString("schema_version"),
                        rows.getString("schema_digest"), rows.getString("requested_by"),
                        rows.getInt("required_approvals"), rows.getString("status"));
            }
        }
    }

    private static List<KnowledgeSchemaApprovalDecision> approvalDecisions(
            Connection connection, String tenant, String requestId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT actor, outcome, reason, decided_at_ms FROM wayang_kg_schema_approval_decision "
                + "WHERE tenant_id = ? AND request_id = ? ORDER BY decided_at_ms, actor")) {
            statement.setString(1, tenant);
            statement.setString(2, requestId);
            List<KnowledgeSchemaApprovalDecision> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) result.add(new KnowledgeSchemaApprovalDecision(rows.getString("actor"),
                        KnowledgeSchemaApprovalDecision.Outcome.valueOf(rows.getString("outcome")),
                        rows.getString("reason"), Instant.ofEpochMilli(rows.getLong("decided_at_ms"))));
            }
            return List.copyOf(result);
        }
    }

    private static void insertPublication(Connection connection, KnowledgeSchemaPublication publication)
            throws SQLException {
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
    }

    private static void updateApprovalStatus(Connection connection, String tenant, String requestId, String status)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE wayang_kg_schema_approval_request SET status = ? "
                + "WHERE tenant_id = ? AND request_id = ? AND status = 'APPROVED'")) {
            statement.setString(1, status);
            statement.setString(2, tenant);
            statement.setString(3, requestId);
            if (statement.executeUpdate() != 1) throw new RagException("approval request was concurrently consumed");
        }
    }

    private static void insertApprovalEvent(Connection connection, KnowledgeSchemaApprovalEvent event)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO wayang_kg_schema_approval_event "
                + "(tenant_id, request_id, event_type, actor, reason, decision_outcome, resulting_status, occurred_at_ms) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, event.tenantId());
            statement.setString(2, event.requestId());
            statement.setString(3, event.type().name());
            statement.setString(4, event.actor());
            statement.setString(5, event.reason());
            statement.setNull(6, Types.VARCHAR);
            statement.setString(7, event.resultingStatus().name());
            statement.setLong(8, event.occurredAt().toEpochMilli());
            statement.executeUpdate();
        }
    }

    private record ApprovalRow(String schemaId, String schemaVersion, String schemaDigest,
            String requestedBy, int requiredApprovals, String status) { }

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
