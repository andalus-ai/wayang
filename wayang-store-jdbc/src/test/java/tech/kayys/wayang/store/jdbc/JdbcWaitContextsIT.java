package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;

import tech.kayys.wayang.runtime.WaitContexts;

/** PostgreSQL integration coverage; skipped unless WAYANG_TEST_JDBC_URL is configured. */
class JdbcWaitContextsIT {

    private JdbcWaitContexts contexts;

    @BeforeEach
    void prepareDatabase() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        Assumptions.assumeTrue(url != null && !url.isBlank(), "WAYANG_TEST_JDBC_URL is not configured");
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        String ddl;
        try (var in = getClass().getResourceAsStream("/wayang/schema-wait-registry.sql")) {
            ddl = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
            for (String statement : ddl.split(";")) {
                if (!statement.replaceAll("--[^\\n]*", "").isBlank()) {
                    st.execute(statement);
                }
            }
            st.execute("DELETE FROM wayang_wait_context");
            st.execute("DELETE FROM wayang_wait");
            st.execute("DELETE FROM wayang_buffered_message");
        }
        contexts = new JdbcWaitContexts(dataSource);
    }

    @Test
    void contextSurvivesAStoreRecreationAndPreservesNumberTypes() {
        contexts.put("token-1", new WaitContexts.Context("review", 3,
                Map.of("retries", 4, "nested", Map.of("enabled", true)),
                Map.of("count", 42, "large", 10_000_000_000L, "ratio", 0.25)));

        WaitContexts.Context restored = new JdbcWaitContexts(
                new JdbcWaitRegistryIT.DriverManagerDataSource(System.getenv("WAYANG_TEST_JDBC_URL")))
                .find("token-1").orElseThrow();

        assertEquals("review", restored.nodeId());
        assertEquals(3, restored.attempt());
        assertEquals(Integer.valueOf(4), restored.nodeConfiguration().get("retries"));
        assertEquals(Integer.valueOf(42), restored.vars().get("count"));
        assertEquals(Long.valueOf(10_000_000_000L), restored.vars().get("large"));
        assertEquals(Double.valueOf(0.25), restored.vars().get("ratio"));
    }

    @Test
    void aTimeLimitSurvivesAStoreRecreationAndOnlyDueLimitsAreExpired() {
        contexts.put("due", new WaitContexts.Context("a", 1, Map.of(), Map.of(), 1_000L));
        contexts.put("exactly-now", new WaitContexts.Context("b", 1, Map.of(), Map.of(), 2_000L));
        contexts.put("later", new WaitContexts.Context("c", 1, Map.of(), Map.of(), 9_000L));
        contexts.put("no-limit", new WaitContexts.Context("d", 1, Map.of(), Map.of()));

        JdbcWaitContexts second = new JdbcWaitContexts(
                new JdbcWaitRegistryIT.DriverManagerDataSource(System.getenv("WAYANG_TEST_JDBC_URL")));
        assertEquals(Long.valueOf(9_000L), second.find("later").orElseThrow().expiresAtMillis());
        assertEquals(null, second.find("no-limit").orElseThrow().expiresAtMillis());
        assertEquals(java.util.List.of("due", "exactly-now"), second.expiredTokens(2_000L), "a limit equal to now is due, oldest first");
        assertEquals(java.util.List.of(), second.expiredTokens(500L));

        second.remove("due");
        assertEquals(java.util.List.of("exactly-now"), second.expiredTokens(2_000L));
        contexts.put("exactly-now", new WaitContexts.Context("b", 2, Map.of(), Map.of(), 5_000L));
        assertEquals(java.util.List.of(), second.expiredTokens(2_000L), "replacing a context replaces its limit");
    }

    @Test
    void aTableCreatedBeforeLimitsExistedGetsTheColumnFromTheSchemaScript() throws Exception {
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(System.getenv("WAYANG_TEST_JDBC_URL"));
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
            st.execute("DROP INDEX IF EXISTS wayang_wait_context_expires");
            st.execute("ALTER TABLE wayang_wait_context DROP COLUMN IF EXISTS expires_ms");
        }
        JdbcSchema.apply(dataSource);
        new JdbcWaitContexts(dataSource).put("t", new WaitContexts.Context("a", 1, Map.of(), Map.of(), 1L));
        assertEquals(java.util.List.of("t"), new JdbcWaitContexts(dataSource).expiredTokens(1L));
    }

    @Test
    void replacementAndRemovalAreVisibleAcrossInstances() {
        contexts.put("token-1", new WaitContexts.Context("review", 1, Map.of(), Map.of()));
        JdbcWaitContexts second = new JdbcWaitContexts(
                new JdbcWaitRegistryIT.DriverManagerDataSource(System.getenv("WAYANG_TEST_JDBC_URL")));
        second.put("token-1", new WaitContexts.Context("review", 2, Map.of(), Map.of("approved", true)));

        assertEquals(2, contexts.find("token-1").orElseThrow().attempt());
        second.remove("token-1");
        assertFalse(contexts.find("token-1").isPresent());
    }

    @Test
    void capacityIsBoundedButExistingContextCanBeUpdated() {
        JdbcWaitContexts limited = new JdbcWaitContexts(
                new JdbcWaitRegistryIT.DriverManagerDataSource(System.getenv("WAYANG_TEST_JDBC_URL")), 1);
        limited.put("token-1", new WaitContexts.Context("one", 1, Map.of(), Map.of()));

        assertThrows(IllegalStateException.class,
                () -> limited.put("token-2", new WaitContexts.Context("two", 1, Map.of(), Map.of())));
        limited.put("token-1", new WaitContexts.Context("one", 2, Map.of(), Map.of()));
        assertEquals(2, limited.find("token-1").orElseThrow().attempt());
    }

    @Test
    void oversizedContextIsRejectedWithoutPersistence() {
        String huge = "x".repeat(JdbcWaitContexts.MAX_CONTEXT_CHARS);
        assertThrows(IllegalStateException.class, () -> contexts.put("large",
                new WaitContexts.Context("node", 1, Map.of(), Map.of("payload", huge))));
        assertTrue(contexts.find("large").isEmpty());
    }
}
