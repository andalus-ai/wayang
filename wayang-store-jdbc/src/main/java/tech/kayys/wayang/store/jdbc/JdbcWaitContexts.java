package tech.kayys.wayang.store.jdbc;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.sql.DataSource;

import tech.kayys.wayang.runtime.WaitContexts;
import tech.kayys.wayang.runtime.json.Json;

/**
 * Shared JDBC-backed continuation contexts for parked Wayang nodes.
 *
 * <p>All writers serialize capacity checks through a singleton guard row.
 * Context values are run data: protect the database and its backups accordingly.
 * The schema is PostgreSQL-oriented, matching {@code schema-wait-registry.sql}.
 */
public final class JdbcWaitContexts implements WaitContexts {

    public static final int DEFAULT_MAX_CONTEXTS = 10_000;
    public static final int MAX_CONTEXT_CHARS = 1_000_000;
    private static final int GUARD_ID = 1;

    private final DataSource dataSource;
    private final int maxContexts;

    public JdbcWaitContexts(DataSource dataSource) {
        this(dataSource, DEFAULT_MAX_CONTEXTS);
    }

    public JdbcWaitContexts(DataSource dataSource, int maxContexts) {
        this.dataSource = java.util.Objects.requireNonNull(dataSource, "dataSource");
        if (maxContexts < 1) {
            throw new IllegalArgumentException("maxContexts must be positive");
        }
        this.maxContexts = maxContexts;
    }

    @Override
    public void put(String token, Context context) {
        java.util.Objects.requireNonNull(token, "token");
        java.util.Objects.requireNonNull(context, "context");
        String json = Json.write(toMap(context));
        if (json.length() > MAX_CONTEXT_CHARS) {
            throw new IllegalStateException("The node's variables are too large to keep while it waits");
        }
        inTransaction(c -> {
            lockCapacity(c);
            try (PreparedStatement update = c.prepareStatement(
                    "UPDATE wayang_wait_context SET context_json = ?, updated_ms = ?, expires_ms = ? WHERE token = ?")) {
                update.setString(1, json);
                update.setLong(2, System.currentTimeMillis());
                setExpiry(update, 3, context.expiresAtMillis());
                update.setString(4, token);
                if (update.executeUpdate() == 1) {
                    return null;
                }
            }
            try (PreparedStatement count = c.prepareStatement("SELECT COUNT(*) FROM wayang_wait_context");
                    ResultSet rs = count.executeQuery()) {
                rs.next();
                if (rs.getLong(1) >= maxContexts) {
                    throw new IllegalStateException("Too many nodes are waiting (limit " + maxContexts + ")");
                }
            }
            try (PreparedStatement insert = c.prepareStatement(
                    "INSERT INTO wayang_wait_context (token, context_json, updated_ms, expires_ms) VALUES (?, ?, ?, ?)")) {
                insert.setString(1, token);
                insert.setString(2, json);
                insert.setLong(3, System.currentTimeMillis());
                setExpiry(insert, 4, context.expiresAtMillis());
                insert.executeUpdate();
            }
            return null;
        }, "put");
    }

    @Override
    public Optional<Context> find(String token) {
        try (Connection c = dataSource.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT context_json, expires_ms FROM wayang_wait_context WHERE token = ?")) {
            ps.setString(1, token);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                long expires = rs.getLong(2);
                return Optional.of(fromJson(rs.getString(1), rs.wasNull() ? null : expires));
            }
        } catch (SQLException | RuntimeException e) {
            if (e instanceof IllegalStateException ise) {
                throw ise;
            }
            throw new IllegalStateException("Wait context lookup failed", e);
        }
    }

    /** At most this many due tokens per call; the next sweep takes the rest. */
    static final int EXPIRED_BATCH = 1_000;

    @Override
    public List<String> expiredTokens(long nowMillis) {
        try (Connection c = dataSource.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT token FROM wayang_wait_context WHERE expires_ms IS NOT NULL AND expires_ms <= ? "
                        + "ORDER BY expires_ms, token LIMIT " + EXPIRED_BATCH)) {
            ps.setLong(1, nowMillis);
            try (ResultSet rs = ps.executeQuery()) {
                List<String> due = new ArrayList<>();
                while (rs.next()) {
                    due.add(rs.getString(1));
                }
                return due;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Wait context expiry lookup failed", e);
        }
    }

    private static void setExpiry(PreparedStatement ps, int index, Long expiresAtMillis) throws SQLException {
        if (expiresAtMillis == null) {
            ps.setNull(index, java.sql.Types.BIGINT);
        } else {
            ps.setLong(index, expiresAtMillis);
        }
    }

    @Override
    public void remove(String token) {
        inTransaction(c -> {
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM wayang_wait_context WHERE token = ?")) {
                ps.setString(1, token);
                ps.executeUpdate();
            }
            return null;
        }, "remove");
    }

    private void lockCapacity(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT guard_id FROM wayang_wait_context_guard WHERE guard_id = ? FOR UPDATE")) {
            ps.setInt(1, GUARD_ID);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalStateException("Wait context schema is not initialized");
                }
            }
        }
    }

    private static Map<String, Object> toMap(Context context) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("nodeId", context.nodeId());
        values.put("attempt", context.attempt());
        values.put("nodeConfiguration", context.nodeConfiguration());
        values.put("vars", context.vars());
        return values;
    }

    @SuppressWarnings("unchecked")
    private static Context fromJson(String json, Long expiresAtMillis) {
        try {
            Object parsed = Json.read(json);
            if (!(parsed instanceof Map<?, ?> map)
                    || !(map.get("nodeId") instanceof String nodeId)
                    || !(map.get("attempt") instanceof Number attempt)
                    || !(map.get("nodeConfiguration") instanceof Map<?, ?> configuration)
                    || !(map.get("vars") instanceof Map<?, ?> vars)) {
                throw new IllegalStateException("Stored wait context has an invalid shape");
            }
            return new Context(nodeId, attempt.intValue(), normalizeMap((Map<String, Object>) configuration),
                    normalizeMap((Map<String, Object>) vars), expiresAtMillis);
        } catch (RuntimeException e) {
            throw new IllegalStateException("Stored wait context cannot be read", e);
        }
    }

    private static Map<String, Object> normalizeMap(Map<String, Object> source) {
        return (Map<String, Object>) normalize(source);
    }

    @SuppressWarnings("unchecked")
    private static Object normalize(Object value) {
        if (value instanceof BigDecimal decimal) {
            try {
                long number = decimal.longValueExact();
                return number >= Integer.MIN_VALUE && number <= Integer.MAX_VALUE ? (Object) (int) number : number;
            } catch (ArithmeticException fractional) {
                return decimal.doubleValue();
            }
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>();
            ((Map<String, Object>) map).forEach((key, item) -> copy.put(key, normalize(item)));
            return copy;
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            list.forEach(item -> copy.add(normalize(item)));
            return copy;
        }
        return value;
    }

    private <T> T inTransaction(SqlWork<T> work, String operation) {
        try (Connection c = dataSource.getConnection()) {
            boolean autoCommit = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                T result = work.apply(c);
                c.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                if (e instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw e;
            } finally {
                c.setAutoCommit(autoCommit);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Wait context " + operation + " failed", e);
        }
    }

    @FunctionalInterface
    private interface SqlWork<T> {
        T apply(Connection connection) throws SQLException;
    }
}
