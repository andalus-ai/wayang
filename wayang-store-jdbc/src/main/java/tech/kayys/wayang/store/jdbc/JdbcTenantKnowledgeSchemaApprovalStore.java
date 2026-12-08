package tech.kayys.wayang.store.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javax.sql.DataSource;

import tech.kayys.wayang.rag.KnowledgeSchemaApprovalDecision;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalEvent;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalRequest;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalRequest.Status;
import tech.kayys.wayang.rag.RagException;
import tech.kayys.wayang.rag.TenantKnowledgeSchemaApprovalStore;

/**
 * PostgreSQL implementation of tenant-scoped schema approvals.
 * Request-row FOR UPDATE locking serializes decisions; each state transition,
 * decision row and append-only audit event commits in one transaction.
 */
public final class JdbcTenantKnowledgeSchemaApprovalStore implements TenantKnowledgeSchemaApprovalStore {
    private final DataSource dataSource;

    public JdbcTenantKnowledgeSchemaApprovalStore(DataSource dataSource) {
        this.dataSource = java.util.Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public void create(KnowledgeSchemaApprovalRequest request) {
        if (request == null) throw new RagException("approval request is required");
        if (request.status() != Status.PENDING || !request.decisions().isEmpty()) {
            throw new RagException("new approval requests must start pending without decisions");
        }
        transaction(connection -> {
            assertSchemaDigest(connection, request);
            assertPolicySnapshot(connection, request);
            int inserted;
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO wayang_kg_schema_approval_request "
                    + "(tenant_id, request_id, schema_id, schema_version, schema_digest, requested_by, reason, "
                    + "required_approvals, created_at_ms, expires_at_ms, status, policy_version, policy_digest) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (tenant_id, request_id) DO NOTHING")) {
                bindRequest(statement, request);
                inserted = statement.executeUpdate();
            }
            if (inserted == 1) insertEligibleApprovers(connection, request);
            KnowledgeSchemaApprovalRequest existing = findRequest(connection, request.tenantId(), request.requestId())
                    .orElseThrow(() -> new SQLException("approval request missing after insert"));
            if (!sameRequest(existing, request)) throw new RagException("approval request ID is immutable");
            if (inserted == 1) {
                insertEvent(connection, new KnowledgeSchemaApprovalEvent(request.tenantId(), request.requestId(),
                        KnowledgeSchemaApprovalEvent.Type.REQUESTED, request.requestedBy(), request.reason(), null,
                        request.status(), request.createdAt()));
            }
            return null;
        });
    }

    @Override
    public Optional<KnowledgeSchemaApprovalRequest> find(String tenantId, String requestId) {
        String tenant = required(tenantId, "tenantId", 200);
        String id = required(requestId, "requestId", 100);
        try (Connection connection = dataSource.getConnection()) {
            return findRequest(connection, tenant, id);
        } catch (SQLException e) {
            throw failure("knowledge schema approval lookup failed", e);
        }
    }

    @Override
    public List<KnowledgeSchemaApprovalRequest> list(String tenantId, int limit) {
        String tenant = required(tenantId, "tenantId", 200);
        if (limit < 1 || limit > 500) throw new RagException("approval request limit must be between 1 and 500");
        String sql = "SELECT request_id FROM wayang_kg_schema_approval_request "
                + "WHERE tenant_id = ? ORDER BY created_at_ms DESC, request_id LIMIT ?";
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenant);
            statement.setInt(2, limit);
            List<String> requestIds = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) requestIds.add(rows.getString(1));
            }
            List<KnowledgeSchemaApprovalRequest> result = new ArrayList<>();
            for (String requestId : requestIds) {
                result.add(findRequest(connection, tenant, requestId)
                        .orElseThrow(() -> new SQLException("approval request disappeared while listing")));
            }
            return List.copyOf(result);
        } catch (SQLException e) {
            throw failure("knowledge schema approval listing failed", e);
        }
    }

    @Override
    public KnowledgeSchemaApprovalRequest decide(String tenantId, String requestId, String actor,
            KnowledgeSchemaApprovalDecision.Outcome outcome, String reason, Instant at) {
        String tenant = required(tenantId, "tenantId", 200);
        String id = required(requestId, "requestId", 100);
        String by = required(actor, "actor", 200);
        String why = required(reason, "reason", 1000);
        if (outcome == null || at == null) throw new RagException("decision outcome and time are required");
        return transaction(connection -> {
            KnowledgeSchemaApprovalRequest current = lockRequest(connection, tenant, id);
            if (by.equals(current.requestedBy())) throw new RagException("requester cannot approve or reject their own request");
            if (!current.eligibleApprovers().isEmpty() && !current.eligibleApprovers().contains(by)) {
                throw new RagException("actor is not an eligible approver under the request's pinned policy");
            }
            Optional<KnowledgeSchemaApprovalDecision> previous = current.decisions().stream()
                    .filter(d -> d.actor().equals(by)).findFirst();
            if (previous.isPresent()) {
                if (previous.get().outcome() == outcome && previous.get().reason().equals(why)) return current;
                throw new RagException("an approval decision is immutable");
            }
            if (current.status() == Status.PENDING && !at.isBefore(current.expiresAt())) {
                return transitionExpiry(connection, current, at);
            }
            if (current.status() != Status.PENDING) throw new RagException("approval request is no longer pending");

            KnowledgeSchemaApprovalDecision decision = new KnowledgeSchemaApprovalDecision(by, outcome, why, at);
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO wayang_kg_schema_approval_decision "
                    + "(tenant_id, request_id, actor, outcome, reason, decided_at_ms) VALUES (?, ?, ?, ?, ?, ?)")) {
                statement.setString(1, tenant);
                statement.setString(2, id);
                statement.setString(3, by);
                statement.setString(4, outcome.name());
                statement.setString(5, why);
                statement.setLong(6, at.toEpochMilli());
                statement.executeUpdate();
            }
            List<KnowledgeSchemaApprovalDecision> decisions = new ArrayList<>(current.decisions());
            decisions.add(decision);
            Status status = outcome == KnowledgeSchemaApprovalDecision.Outcome.REJECT ? Status.REJECTED
                    : decisions.stream().filter(d -> d.outcome() == KnowledgeSchemaApprovalDecision.Outcome.APPROVE).count()
                            >= current.requiredApprovals() ? Status.APPROVED : Status.PENDING;
            updateStatus(connection, tenant, id, status);
            insertEvent(connection, new KnowledgeSchemaApprovalEvent(tenant, id,
                    KnowledgeSchemaApprovalEvent.Type.DECISION_RECORDED, by, why, outcome, status, at));
            return copy(current, status, decisions);
        });
    }

    @Override
    public KnowledgeSchemaApprovalRequest revoke(String tenantId, String requestId, String actor,
            String reason, Instant at) {
        String tenant = required(tenantId, "tenantId", 200);
        String id = required(requestId, "requestId", 100);
        String by = required(actor, "actor", 200);
        String why = required(reason, "reason", 1000);
        if (at == null) throw new RagException("revocation time is required");
        return transaction(connection -> {
            KnowledgeSchemaApprovalRequest current = lockRequest(connection, tenant, id);
            if (current.status() == Status.PENDING && !at.isBefore(current.expiresAt())) {
                return transitionExpiry(connection, current, at);
            }
            if (current.status() != Status.PENDING && current.status() != Status.APPROVED) {
                throw new RagException("approval request cannot be revoked from its current state");
            }
            updateStatus(connection, tenant, id, Status.REVOKED);
            insertEvent(connection, new KnowledgeSchemaApprovalEvent(tenant, id,
                    KnowledgeSchemaApprovalEvent.Type.REVOKED, by, why, null, Status.REVOKED, at));
            return copy(current, Status.REVOKED, current.decisions());
        });
    }

    @Override
    public KnowledgeSchemaApprovalRequest expire(String tenantId, String requestId, Instant at) {
        String tenant = required(tenantId, "tenantId", 200);
        String id = required(requestId, "requestId", 100);
        if (at == null) throw new RagException("expiry check time is required");
        return transaction(connection -> {
            KnowledgeSchemaApprovalRequest current = lockRequest(connection, tenant, id);
            if (current.status() == Status.PENDING && !at.isBefore(current.expiresAt())) {
                return transitionExpiry(connection, current, at);
            }
            return current;
        });
    }

    @Override
    public List<KnowledgeSchemaApprovalEvent> history(String tenantId, String requestId, int limit) {
        String tenant = required(tenantId, "tenantId", 200);
        String id = required(requestId, "requestId", 100);
        if (limit < 1 || limit > 500) throw new RagException("approval history limit must be between 1 and 500");
        try (Connection connection = dataSource.getConnection()) {
            if (findRequest(connection, tenant, id).isEmpty()) throw new RagException("approval request was not found for this tenant");
            return history(connection, tenant, id, limit);
        } catch (SQLException e) {
            throw failure("knowledge schema approval history lookup failed", e);
        }
    }

    private static KnowledgeSchemaApprovalRequest transitionExpiry(Connection connection,
            KnowledgeSchemaApprovalRequest current, Instant at) throws SQLException {
        updateStatus(connection, current.tenantId(), current.requestId(), Status.EXPIRED);
        insertEvent(connection, new KnowledgeSchemaApprovalEvent(current.tenantId(), current.requestId(),
                KnowledgeSchemaApprovalEvent.Type.EXPIRED, "system", "approval request expired", null, Status.EXPIRED, at));
        return copy(current, Status.EXPIRED, current.decisions());
    }

    private static KnowledgeSchemaApprovalRequest lockRequest(Connection connection, String tenant, String id)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT request_id FROM wayang_kg_schema_approval_request WHERE tenant_id = ? AND request_id = ? FOR UPDATE")) {
            statement.setString(1, tenant);
            statement.setString(2, id);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) throw new RagException("approval request was not found for this tenant");
            }
        }
        return findRequest(connection, tenant, id).orElseThrow(() -> new SQLException("locked approval request disappeared"));
    }

    private static Optional<KnowledgeSchemaApprovalRequest> findRequest(Connection connection, String tenant, String id)
            throws SQLException {
        String sql = "SELECT schema_id, schema_version, schema_digest, requested_by, reason, required_approvals, "
                + "created_at_ms, expires_at_ms, status, policy_version, policy_digest FROM wayang_kg_schema_approval_request "
                + "WHERE tenant_id = ? AND request_id = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenant);
            statement.setString(2, id);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) return Optional.empty();
                List<KnowledgeSchemaApprovalDecision> decisions = decisions(connection, tenant, id);
                return Optional.of(new KnowledgeSchemaApprovalRequest(id, tenant, rows.getString("schema_id"),
                        rows.getString("schema_version"), rows.getString("schema_digest"), rows.getString("requested_by"),
                        rows.getString("reason"), rows.getInt("required_approvals"),
                        policyVersion(rows), rows.getString("policy_digest"),
                        eligibleApprovers(connection, tenant, id),
                        Instant.ofEpochMilli(rows.getLong("created_at_ms")),
                        Instant.ofEpochMilli(rows.getLong("expires_at_ms")),
                        Status.valueOf(rows.getString("status")), decisions));
            }
        }
    }

    private static int policyVersion(ResultSet rows) throws SQLException {
        int version = rows.getInt("policy_version");
        return rows.wasNull() ? 0 : version;
    }

    private static void insertEligibleApprovers(Connection connection, KnowledgeSchemaApprovalRequest request)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO wayang_kg_schema_approval_request_eligible_approver (tenant_id, request_id, actor) VALUES (?, ?, ?)")) {
            for (String actor : request.eligibleApprovers()) {
                statement.setString(1, request.tenantId());
                statement.setString(2, request.requestId());
                statement.setString(3, actor);
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private static java.util.Set<String> eligibleApprovers(Connection connection, String tenant, String id)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT actor FROM wayang_kg_schema_approval_request_eligible_approver "
                + "WHERE tenant_id = ? AND request_id = ? ORDER BY actor")) {
            statement.setString(1, tenant);
            statement.setString(2, id);
            try (ResultSet rows = statement.executeQuery()) {
                java.util.LinkedHashSet<String> result = new java.util.LinkedHashSet<>();
                while (rows.next()) result.add(rows.getString(1));
                return java.util.Set.copyOf(result);
            }
        }
    }

    private static List<KnowledgeSchemaApprovalDecision> decisions(Connection connection, String tenant, String id)
            throws SQLException {
        String sql = "SELECT actor, outcome, reason, decided_at_ms FROM wayang_kg_schema_approval_decision "
                + "WHERE tenant_id = ? AND request_id = ? ORDER BY decided_at_ms, actor";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenant);
            statement.setString(2, id);
            List<KnowledgeSchemaApprovalDecision> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) result.add(new KnowledgeSchemaApprovalDecision(rows.getString("actor"),
                        KnowledgeSchemaApprovalDecision.Outcome.valueOf(rows.getString("outcome")),
                        rows.getString("reason"), Instant.ofEpochMilli(rows.getLong("decided_at_ms"))));
            }
            return List.copyOf(result);
        }
    }

    private static List<KnowledgeSchemaApprovalEvent> history(Connection connection, String tenant, String id, int limit)
            throws SQLException {
        String sql = "SELECT event_type, actor, reason, decision_outcome, resulting_status, occurred_at_ms "
                + "FROM wayang_kg_schema_approval_event WHERE tenant_id = ? AND request_id = ? "
                + "ORDER BY event_id LIMIT ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenant);
            statement.setString(2, id);
            statement.setInt(3, limit);
            List<KnowledgeSchemaApprovalEvent> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    String decision = rows.getString("decision_outcome");
                    result.add(new KnowledgeSchemaApprovalEvent(tenant, id,
                            KnowledgeSchemaApprovalEvent.Type.valueOf(rows.getString("event_type")),
                            rows.getString("actor"), rows.getString("reason"),
                            decision == null ? null : KnowledgeSchemaApprovalDecision.Outcome.valueOf(decision),
                            Status.valueOf(rows.getString("resulting_status")),
                            Instant.ofEpochMilli(rows.getLong("occurred_at_ms"))));
                }
            }
            return List.copyOf(result);
        }
    }

    private static void insertEvent(Connection connection, KnowledgeSchemaApprovalEvent event) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO wayang_kg_schema_approval_event "
                + "(tenant_id, request_id, event_type, actor, reason, decision_outcome, resulting_status, occurred_at_ms) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, event.tenantId());
            statement.setString(2, event.requestId());
            statement.setString(3, event.type().name());
            statement.setString(4, event.actor());
            statement.setString(5, event.reason());
            if (event.decision() == null) statement.setNull(6, Types.VARCHAR);
            else statement.setString(6, event.decision().name());
            statement.setString(7, event.resultingStatus().name());
            statement.setLong(8, event.occurredAt().toEpochMilli());
            statement.executeUpdate();
        }
    }

    private static void updateStatus(Connection connection, String tenant, String id, Status status) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE wayang_kg_schema_approval_request SET status = ? WHERE tenant_id = ? AND request_id = ?")) {
            statement.setString(1, status.name());
            statement.setString(2, tenant);
            statement.setString(3, id);
            if (statement.executeUpdate() != 1) throw new SQLException("approval request disappeared during transition");
        }
    }

    private static void assertPolicySnapshot(Connection connection, KnowledgeSchemaApprovalRequest request)
            throws SQLException {
        if (request.approvalPolicyVersion() == 0) return; // legacy request created before tenant policy governance
        String sql = "SELECT required_approvals, maximum_lifetime_seconds, policy_digest "
                + "FROM wayang_kg_schema_approval_policy_version WHERE tenant_id = ? AND policy_version = ? FOR SHARE";
        int quorum;
        long maximumLifetime;
        String digest;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, request.tenantId());
            statement.setInt(2, request.approvalPolicyVersion());
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) throw new RagException("approval policy revision is not registered for this tenant");
                quorum = rows.getInt("required_approvals");
                maximumLifetime = rows.getLong("maximum_lifetime_seconds");
                digest = rows.getString("policy_digest");
            }
        }
        if (quorum != request.requiredApprovals() || !digest.equals(request.approvalPolicyDigest())) {
            throw new RagException("approval request policy snapshot does not match its immutable tenant policy revision");
        }
        if (request.expiresAt().isAfter(request.createdAt().plusSeconds(maximumLifetime))) {
            throw new RagException("approval request expiry exceeds its pinned tenant policy");
        }
        java.util.Set<String> storedApprovers = new java.util.HashSet<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT actor FROM wayang_kg_schema_approval_policy_approver WHERE tenant_id = ? AND policy_version = ?")) {
            statement.setString(1, request.tenantId());
            statement.setInt(2, request.approvalPolicyVersion());
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) storedApprovers.add(rows.getString(1));
            }
        }
        if (!storedApprovers.equals(request.eligibleApprovers())) {
            throw new RagException("approval request eligible approvers do not match its pinned tenant policy");
        }
    }

    private static void assertSchemaDigest(Connection connection, KnowledgeSchemaApprovalRequest request)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT content_sha256 FROM wayang_kg_schema_version "
                + "WHERE tenant_id = ? AND schema_id = ? AND schema_version = ? FOR SHARE")) {
            statement.setString(1, request.tenantId());
            statement.setString(2, request.schemaId());
            statement.setString(3, request.schemaVersion());
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) throw new RagException("schema version is not registered for this tenant");
                if (!request.schemaDigest().equals(rows.getString("content_sha256"))) {
                    throw new RagException("approval digest does not match the registered schema content");
                }
            }
        }
    }

    private static void bindRequest(PreparedStatement statement, KnowledgeSchemaApprovalRequest request)
            throws SQLException {
        statement.setString(1, request.tenantId());
        statement.setString(2, request.requestId());
        statement.setString(3, request.schemaId());
        statement.setString(4, request.schemaVersion());
        statement.setString(5, request.schemaDigest());
        statement.setString(6, request.requestedBy());
        statement.setString(7, request.reason());
        statement.setInt(8, request.requiredApprovals());
        statement.setLong(9, request.createdAt().toEpochMilli());
        statement.setLong(10, request.expiresAt().toEpochMilli());
        statement.setString(11, request.status().name());
        if (request.approvalPolicyVersion() == 0) statement.setNull(12, Types.INTEGER);
        else statement.setInt(12, request.approvalPolicyVersion());
        statement.setString(13, request.approvalPolicyDigest());
    }

    private static boolean sameRequest(KnowledgeSchemaApprovalRequest left, KnowledgeSchemaApprovalRequest right) {
        return left.requestId().equals(right.requestId()) && left.tenantId().equals(right.tenantId())
                && left.schemaId().equals(right.schemaId()) && left.schemaVersion().equals(right.schemaVersion())
                && left.schemaDigest().equals(right.schemaDigest()) && left.requestedBy().equals(right.requestedBy())
                && left.reason().equals(right.reason()) && left.requiredApprovals() == right.requiredApprovals()
                && left.approvalPolicyVersion() == right.approvalPolicyVersion()
                && left.approvalPolicyDigest().equals(right.approvalPolicyDigest())
                && left.eligibleApprovers().equals(right.eligibleApprovers())
                && left.createdAt().equals(right.createdAt()) && left.expiresAt().equals(right.expiresAt());
    }

    private static KnowledgeSchemaApprovalRequest copy(KnowledgeSchemaApprovalRequest current, Status status,
            List<KnowledgeSchemaApprovalDecision> decisions) {
        return new KnowledgeSchemaApprovalRequest(current.requestId(), current.tenantId(), current.schemaId(),
                current.schemaVersion(), current.schemaDigest(), current.requestedBy(), current.reason(),
                current.requiredApprovals(), current.approvalPolicyVersion(), current.approvalPolicyDigest(),
                current.eligibleApprovers(), current.createdAt(), current.expiresAt(), status, decisions);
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
                throw failure("knowledge schema approval transaction failed", (SQLException) e);
            } finally {
                try { connection.setAutoCommit(autoCommit); } catch (SQLException ignored) { /* connection closes */ }
            }
        } catch (SQLException e) {
            throw failure("knowledge schema approval transaction failed", e);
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
