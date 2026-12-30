package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tech.kayys.wayang.agent.AgentToolApprovalReceiptStore;

/** PostgreSQL integration coverage; skipped unless WAYANG_TEST_JDBC_URL is configured. */
class JdbcAgentToolApprovalReceiptStoreIT {
    private javax.sql.DataSource dataSource;
    private JdbcAgentToolApprovalReceiptStore store;

    @BeforeEach
    void prepareDatabase() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        Assumptions.assumeTrue(url != null && !url.isBlank(), "WAYANG_TEST_JDBC_URL is not configured");
        dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        String ddl;
        try (var in = getClass().getResourceAsStream("/wayang/schema-agent-approval-receipts.sql")) {
            ddl = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
            for (String statement : ddl.split(";")) {
                if (!statement.replaceAll("--[^\\n]*", "").isBlank()) st.execute(statement);
            }
            st.execute("DELETE FROM wayang_agent_approval_receipt");
        }
        store = new JdbcAgentToolApprovalReceiptStore(dataSource);
    }

    private static AgentToolApprovalReceiptStore.Binding binding(String runId) {
        return new AgentToolApprovalReceiptStore.Binding("tenant", "project", runId, "actor", "agent",
                "calendar_create", "gcal", "events.create", "1.0.0", "project.calendar",
                Map.of("summary", "Planning"));
    }

    @Test
    void receiptSurvivesStoreRecreationAndIsConsumedOnlyOnce() {
        Instant now = Instant.parse("2026-12-30T00:00:00Z");
        var issued = store.issue(binding("run-1"), now.plusSeconds(60));
        var restarted = new JdbcAgentToolApprovalReceiptStore(dataSource);

        assertTrue(restarted.consume(issued.receipt(), binding("run-1"), now));
        assertFalse(store.consume(issued.receipt(), binding("run-1"), now));
    }

    @Test
    void wrongInvocationAndExpiredReceiptDoNotConsumeTheReceipt() {
        Instant now = Instant.parse("2026-12-30T00:00:00Z");
        var issued = store.issue(binding("run-1"), now.plusSeconds(60));

        assertFalse(store.consume(issued.receipt(), binding("run-2"), now));
        assertFalse(store.consume(issued.receipt(), binding("run-1"), now.plusSeconds(60)));
        assertTrue(store.consume(issued.receipt(), binding("run-1"), now));
    }

    @Test
    void revokedReceiptCannotBeUsed() {
        Instant now = Instant.parse("2026-12-30T00:00:00Z");
        var issued = store.issue(binding("run-1"), now.plusSeconds(60));
        assertTrue(store.revoke(issued.receipt()));
        assertFalse(store.consume(issued.receipt(), binding("run-1"), now));
    }
}
