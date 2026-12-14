package tech.kayys.wayang.store.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.sql.DataSource;
import tech.kayys.wayang.agent.AgentPackageArtifactCatalog;
import tech.kayys.wayang.agent.AgentPackageArtifactGcCandidateSource;

/** PostgreSQL bounded candidate scan; claimDigest remains the authoritative atomic recheck. */
public final class JdbcAgentPackageArtifactGcCandidateSource implements AgentPackageArtifactGcCandidateSource {
    private final DataSource dataSource;

    public JdbcAgentPackageArtifactGcCandidateSource(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public List<AgentPackageArtifactCatalog.DigestLifecycle> findCandidates(Instant eligibleBefore, int limit) {
        Objects.requireNonNull(eligibleBefore, "eligibleBefore");
        if (limit < 1 || limit > 10_000) throw new IllegalArgumentException("limit must be between 1 and 10000");
        String sql = """
                SELECT d.artifact_sha256, d.state, d.created_ms, d.unreferenced_since_ms,
                       d.lease_until_ms, d.attempt_count
                FROM wayang_agent_package_digest d
                WHERE d.unreferenced_since_ms IS NOT NULL
                  AND d.unreferenced_since_ms <= ?
                  AND (
                    d.state = 'AVAILABLE'
                    OR (d.state IN ('GC_CLAIMED', 'DELETING')
                        AND d.lease_until_ms <= (extract(epoch from clock_timestamp()) * 1000)::bigint)
                  )
                  AND NOT (d.publication_token IS NOT NULL
                      AND d.publication_lease_until_ms >
                          (extract(epoch from clock_timestamp()) * 1000)::bigint)
                  AND NOT EXISTS (
                    SELECT 1 FROM wayang_agent_package_artifact a
                    WHERE a.artifact_sha256 = d.artifact_sha256 AND a.retired_ms IS NULL
                  )
                  AND NOT EXISTS (
                    SELECT 1
                    FROM wayang_agent_package_reference r
                    JOIN wayang_agent_package_artifact a
                      ON a.package_id = r.package_id AND a.package_version = r.package_version
                    WHERE a.artifact_sha256 = d.artifact_sha256
                  )
                ORDER BY d.unreferenced_since_ms, d.artifact_sha256
                LIMIT ?
                """;
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, eligibleBefore.toEpochMilli());
            statement.setInt(2, limit);
            List<AgentPackageArtifactCatalog.DigestLifecycle> result = new ArrayList<>();
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    long unreferenced = rs.getLong(4);
                    Instant unreferencedSince = rs.wasNull() ? null : Instant.ofEpochMilli(unreferenced);
                    long lease = rs.getLong(5);
                    Instant leaseUntil = rs.wasNull() ? null : Instant.ofEpochMilli(lease);
                    result.add(new AgentPackageArtifactCatalog.DigestLifecycle(
                            rs.getString(1).trim(),
                            AgentPackageArtifactCatalog.DigestState.valueOf(rs.getString(2)),
                            Instant.ofEpochMilli(rs.getLong(3)), unreferencedSince, leaseUntil, rs.getInt(6)));
                }
            }
            return List.copyOf(result);
        } catch (SQLException e) {
            throw new IllegalStateException("Agent Package GC candidate scan failed: " + e.getMessage(), e);
        }
    }
}
