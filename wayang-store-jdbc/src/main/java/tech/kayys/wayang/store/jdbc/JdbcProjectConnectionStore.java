package tech.kayys.wayang.store.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javax.sql.DataSource;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.oauth.ProjectConnectionReference;
import tech.kayys.wayang.api.oauth.ProjectConnectionStore;

/** JDBC persistence for project aliases; foreign keys cascade when the project/account is removed. */
public final class JdbcProjectConnectionStore implements ProjectConnectionStore {

    private static final String COLS = "tenant_id, project_id, reference_id, connection_id, created_by, created_ms, updated_ms";
    private final DataSource ds;

    public JdbcProjectConnectionStore(DataSource ds) {
        this.ds = java.util.Objects.requireNonNull(ds, "ds");
    }

    @Override
    public void create(ProjectConnectionReference x) {
        try (Connection c = ds.getConnection(); PreparedStatement ps = c.prepareStatement(
                "INSERT INTO wayang_project_oauth_reference (" + COLS + ") VALUES (?,?,?,?,?,?,?)")) {
            ps.setString(1, x.tenantId());
            ps.setString(2, x.projectId());
            ps.setString(3, x.reference());
            ps.setString(4, x.connectionId());
            ps.setString(5, x.createdBy());
            ps.setLong(6, x.createdAt().toEpochMilli());
            ps.setLong(7, x.updatedAt().toEpochMilli());
            ps.executeUpdate();
        } catch (SQLException e) {
            if ("23505".equals(e.getSQLState())) {
                throw new ApiException(ApiException.Code.CONFLICT,
                        "Project connection reference '" + x.reference() + "' already exists");
            }
            if ("23503".equals(e.getSQLState())) {
                throw ApiException.notFound("Project or OAuth connection");
            }
            throw failure("create", e);
        }
    }

    @Override
    public Optional<ProjectConnectionReference> get(String tenantId, String projectId, String reference) {
        return query("SELECT " + COLS + " FROM wayang_project_oauth_reference "
                + "WHERE tenant_id = ? AND project_id = ? AND reference_id = ?", tenantId, projectId, reference)
                .stream().findFirst();
    }

    @Override
    public List<ProjectConnectionReference> list(String tenantId, String projectId) {
        return query("SELECT " + COLS + " FROM wayang_project_oauth_reference "
                + "WHERE tenant_id = ? AND project_id = ? ORDER BY reference_id", tenantId, projectId);
    }

    @Override
    public boolean delete(String tenantId, String projectId, String reference) {
        return executeDelete("DELETE FROM wayang_project_oauth_reference WHERE tenant_id = ? AND project_id = ? AND reference_id = ?",
                tenantId, projectId, reference) > 0;
    }

    @Override
    public int deleteProject(String tenantId, String projectId) {
        return executeDelete("DELETE FROM wayang_project_oauth_reference WHERE tenant_id = ? AND project_id = ?",
                tenantId, projectId);
    }

    @Override
    public int deleteConnection(String tenantId, String connectionId) {
        return executeDelete("DELETE FROM wayang_project_oauth_reference WHERE tenant_id = ? AND connection_id = ?",
                tenantId, connectionId);
    }

    private List<ProjectConnectionReference> query(String sql, String... args) {
        try (Connection c = ds.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) ps.setString(i + 1, args[i]);
            List<ProjectConnectionReference> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new ProjectConnectionReference(rs.getString(1), rs.getString(2), rs.getString(3),
                            rs.getString(4), rs.getString(5), Instant.ofEpochMilli(rs.getLong(6)),
                            Instant.ofEpochMilli(rs.getLong(7))));
                }
            }
            return List.copyOf(out);
        } catch (SQLException e) {
            throw failure("query", e);
        }
    }

    /** Not named delete: with three string arguments a call would bind to the public delete(tenant, project, reference) and return a boolean. */
    private int executeDelete(String sql, String... args) {
        try (Connection c = ds.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) ps.setString(i + 1, args[i]);
            return ps.executeUpdate();
        } catch (SQLException e) {
            throw failure("delete", e);
        }
    }

    private static ApiException failure(String operation, SQLException e) {
        return new ApiException(ApiException.Code.UNAVAILABLE,
                "Project connection store " + operation + " failed: " + e.getMessage());
    }
}
