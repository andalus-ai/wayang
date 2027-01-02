package tech.kayys.wayang.integration.camel.database;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Set;
import javax.sql.DataSource;

import tech.kayys.wayang.integration.ir.DatabaseEndpointConfiguration;

/**
 * Resolves an administrator-owned datasource policy for one authenticated tenant and
 * one approved statement. Implementations must never resolve from workflow-supplied
 * JDBC URLs, usernames, passwords, or arbitrary datasource names.
 */
@FunctionalInterface
public interface DatabasePolicyResolver {
    ResolvedDatabasePolicy resolve(String tenantId, String dataSourcePolicyId,
                                   String statementId, DatabaseEndpointConfiguration.Operation operation);

    /**
     * A resolved, bounded datasource capability. The DataSource is host-owned (normally
     * a managed pool); this contract deliberately does not expose credentials or URLs.
     */
    final class ResolvedDatabasePolicy {
        private final String tenantId;
        private final String policyId;
        private final DataSource dataSource;
        private final Set<String> allowedStatementIds;
        private final Set<DatabaseEndpointConfiguration.Operation> allowedOperations;
        private final int maxFetchSize;
        private final int maxRows;
        private final int maxQueryTimeoutSeconds;

        public ResolvedDatabasePolicy(String tenantId, String policyId, DataSource dataSource,
                Set<String> allowedStatementIds,
                Set<DatabaseEndpointConfiguration.Operation> allowedOperations,
                int maxFetchSize, int maxRows, int maxQueryTimeoutSeconds) {
            this.tenantId = required(tenantId, "tenantId");
            this.policyId = required(policyId, "policyId");
            this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
            this.allowedStatementIds = Set.copyOf(Objects.requireNonNull(allowedStatementIds, "allowedStatementIds"));
            this.allowedOperations = Set.copyOf(Objects.requireNonNull(allowedOperations, "allowedOperations"));
            if (this.allowedStatementIds.isEmpty() || this.allowedStatementIds.stream().anyMatch(String::isBlank)) {
                throw new IllegalArgumentException("At least one non-blank statement ID must be allowed");
            }
            if (this.allowedOperations.isEmpty() || this.allowedOperations.contains(null)) {
                throw new IllegalArgumentException("At least one database operation must be allowed");
            }
            if (maxFetchSize < 1 || maxFetchSize > 10_000) {
                throw new IllegalArgumentException("maxFetchSize must be between 1 and 10000");
            }
            if (maxRows < 1 || maxRows > 1_000_000) {
                throw new IllegalArgumentException("maxRows must be between 1 and 1000000");
            }
            if (maxQueryTimeoutSeconds < 1 || maxQueryTimeoutSeconds > 300) {
                throw new IllegalArgumentException("maxQueryTimeoutSeconds must be between 1 and 300");
            }
            this.maxFetchSize = maxFetchSize;
            this.maxRows = maxRows;
            this.maxQueryTimeoutSeconds = maxQueryTimeoutSeconds;
        }

        public String tenantId() { return tenantId; }
        public String policyId() { return policyId; }
        public DataSource dataSource() { return dataSource; }
        public Set<String> allowedStatementIds() { return allowedStatementIds; }
        public Set<DatabaseEndpointConfiguration.Operation> allowedOperations() { return allowedOperations; }
        public int maxFetchSize() { return maxFetchSize; }
        public int maxRows() { return maxRows; }
        public int maxQueryTimeoutSeconds() { return maxQueryTimeoutSeconds; }

        /** Validate endpoint limits against the stricter operator-owned policy limits. */
        public void validate(DatabaseEndpointConfiguration configuration, String statementId) {
            Objects.requireNonNull(configuration, "configuration");
            if (!allowedStatementIds.contains(required(statementId, "statementId"))) {
                throw new SecurityException("Database statement is not allowed by the resolved policy");
            }
            if (!allowedOperations.contains(configuration.operation())) {
                throw new SecurityException("Database operation is not allowed by the resolved policy");
            }
            if (configuration.fetchSize() > maxFetchSize || configuration.maxRows() > maxRows
                    || configuration.queryTimeoutSeconds() > maxQueryTimeoutSeconds) {
                throw new SecurityException("Database endpoint limits exceed the resolved operator policy");
            }
        }

        @Override
        public String toString() {
            return "ResolvedDatabasePolicy[tenantId=" + tenantId + ", policyId=" + policyId
                    + ", allowedStatementCount=" + allowedStatementIds.size()
                    + ", allowedOperations=" + allowedOperations + ", limits="
                    + maxFetchSize + "/" + maxRows + "/" + maxQueryTimeoutSeconds + "]";
        }

        private static String required(String value, String field) {
            if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
            return value;
        }
    }
}
