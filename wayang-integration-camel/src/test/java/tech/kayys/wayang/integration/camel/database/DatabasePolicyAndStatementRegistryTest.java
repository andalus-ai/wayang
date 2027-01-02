package tech.kayys.wayang.integration.camel.database;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.JDBCType;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.integration.ir.DatabaseEndpointConfiguration;

class DatabasePolicyAndStatementRegistryTest {
    @Test
    void statementRegistryAcceptsOnlyApprovedSinglePreparedStatements() {
        var select = new DatabaseStatementDefinition("orders.by-id",
                DatabaseEndpointConfiguration.Operation.SELECT,
                "SELECT id, status FROM orders WHERE id = ?",
                List.of(new DatabaseStatementDefinition.Parameter("orderId", JDBCType.BIGINT, true, false)));
        var registry = new DatabaseStatementRegistry(List.of(select));
        assertSame(select, registry.require("orders.by-id"));
        assertThrows(SecurityException.class, () -> registry.require("orders.delete-all"));
    }

    @Test
    void rejectsStatementChainingAndPlaceholderMismatches() {
        assertThrows(IllegalArgumentException.class, () -> new DatabaseStatementDefinition("orders.bad",
                DatabaseEndpointConfiguration.Operation.EXECUTE,
                "DELETE FROM orders WHERE id = ?; DELETE FROM users",
                List.of(new DatabaseStatementDefinition.Parameter("id", JDBCType.BIGINT, true, false))));
        assertThrows(IllegalArgumentException.class, () -> new DatabaseStatementDefinition("orders.bad",
                DatabaseEndpointConfiguration.Operation.SELECT, "SELECT * FROM orders WHERE id = ?",
                List.of()));
    }

    @Test
    void rejectsOperationAndSqlVerbMismatch() {
        assertThrows(IllegalArgumentException.class, () -> new DatabaseStatementDefinition("orders.bad",
                DatabaseEndpointConfiguration.Operation.EXECUTE, "SELECT * FROM orders", List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DatabaseStatementDefinition("orders.bad",
                DatabaseEndpointConfiguration.Operation.SELECT, "UPDATE orders SET status = 'x'", List.of()));
    }

    @Test
    void policyLimitsAreOperatorOwnedAndTenantScoped() {
        var dataSource = new javax.sql.DataSource() {
            public java.sql.Connection getConnection() { throw new UnsupportedOperationException(); }
            public java.sql.Connection getConnection(String u, String p) { throw new UnsupportedOperationException(); }
            public java.io.PrintWriter getLogWriter() { return null; }
            public void setLogWriter(java.io.PrintWriter out) { }
            public void setLoginTimeout(int seconds) { }
            public int getLoginTimeout() { return 0; }
            public java.util.logging.Logger getParentLogger() { return java.util.logging.Logger.getGlobal(); }
            public <T> T unwrap(Class<T> type) throws java.sql.SQLException { throw new java.sql.SQLException(); }
            public boolean isWrapperFor(Class<?> type) { return false; }
        };
        var policy = new StaticDatabasePolicyResolver.Policy("tenant-a", "postgres-main", dataSource,
                Set.of("orders.by-id"), Set.of(DatabaseEndpointConfiguration.Operation.SELECT), 100, 500, 20);
        var resolver = new StaticDatabasePolicyResolver(List.of(policy));
        assertThrows(SecurityException.class, () -> resolver.resolve("tenant-b", "postgres-main",
                "orders.by-id", DatabaseEndpointConfiguration.Operation.SELECT));
        var resolved = resolver.resolve("tenant-a", "postgres-main", "orders.by-id",
                DatabaseEndpointConfiguration.Operation.SELECT);
        var endpoint = new DatabaseEndpointConfiguration("postgres-main", "orders.by-id",
                DatabaseEndpointConfiguration.Operation.SELECT, 50, 200, 10);
        assertDoesNotThrow(() -> resolved.validate(endpoint, "orders.by-id"));
        var excessive = new DatabaseEndpointConfiguration("postgres-main", "orders.by-id",
                DatabaseEndpointConfiguration.Operation.SELECT, 101, 200, 10);
        assertThrows(SecurityException.class, () -> resolved.validate(excessive, "orders.by-id"));
    }
}
