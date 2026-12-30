package tech.kayys.wayang.store.jdbc;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;

import javax.sql.DataSource;

import tech.kayys.wayang.agent.AgentToolApprovalReceiptStore;

/**
 * PostgreSQL-backed one-time approval receipts. The database stores only
 * digests; consume is a single conditional UPDATE so concurrent workers cannot
 * both authorize the same receipt.
 */
public final class JdbcAgentToolApprovalReceiptStore implements AgentToolApprovalReceiptStore {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final DataSource dataSource;

    public JdbcAgentToolApprovalReceiptStore(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public Issued issue(Binding binding, Instant expiresAt) {
        Objects.requireNonNull(binding, "binding");
        Objects.requireNonNull(expiresAt, "expiresAt");
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String receipt = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        try (Connection c = dataSource.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO wayang_agent_approval_receipt (receipt_hash, binding_hash, expires_ms, created_ms) VALUES (?,?,?,?)")) {
            ps.setString(1, digest(receipt));
            ps.setString(2, binding.fingerprint());
            ps.setLong(3, expiresAt.toEpochMilli());
            ps.setLong(4, System.currentTimeMillis());
            ps.executeUpdate();
            return new Issued(receipt, expiresAt);
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot issue agent approval receipt", e);
        }
    }

    @Override
    public boolean consume(String receipt, Binding binding, Instant now) {
        if (receipt == null || receipt.isBlank() || binding == null || now == null) return false;
        try (Connection c = dataSource.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "UPDATE wayang_agent_approval_receipt SET consumed_ms = ? "
                        + "WHERE receipt_hash = ? AND binding_hash = ? AND consumed_ms IS NULL AND expires_ms > ?")) {
            ps.setLong(1, now.toEpochMilli());
            ps.setString(2, digest(receipt));
            ps.setString(3, binding.fingerprint());
            ps.setLong(4, now.toEpochMilli());
            return ps.executeUpdate() == 1;
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot consume agent approval receipt", e);
        }
    }

    @Override
    public boolean revoke(String receipt) {
        if (receipt == null || receipt.isBlank()) return false;
        try (Connection c = dataSource.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "DELETE FROM wayang_agent_approval_receipt WHERE receipt_hash = ? AND consumed_ms IS NULL")) {
            ps.setString(1, digest(receipt));
            return ps.executeUpdate() == 1;
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot revoke agent approval receipt", e);
        }
    }

    private static String digest(String receipt) {
        try {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(receipt.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
