package tech.kayys.wayang.integration.camel.database;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import javax.sql.DataSource;

import tech.kayys.wayang.integration.ir.DatabaseEndpointConfiguration;

/**
 * Immutable operator-wired policy registry. Datasources are injected by the host;
 * no workflow data can create or reconfigure a connection pool.
 */
public final class StaticDatabasePolicyResolver implements DatabasePolicyResolver {
    private final Map<PolicyKey, Policy> policies;

    public StaticDatabasePolicyResolver(Collection<Policy> policies) {
        Objects.requireNonNull(policies, "policies");
        Map<PolicyKey, Policy> copy = new LinkedHashMap<>();
        for (Policy policy : policies) {
            Objects.requireNonNull(policy, "policy");
            PolicyKey key = new PolicyKey(policy.tenantId(), policy.policyId());
            if (copy.putIfAbsent(key, policy) != null) {
                throw new IllegalArgumentException("Duplicate database policy for tenant and policy ID");
            }
        }
        if (copy.isEmpty()) throw new IllegalArgumentException("At least one database policy is required");
        this.policies = Map.copyOf(copy);
    }

    @Override
    public ResolvedDatabasePolicy resolve(String tenantId, String dataSourcePolicyId,
            String statementId, DatabaseEndpointConfiguration.Operation operation) {
        Policy policy = policies.get(new PolicyKey(tenantId, dataSourcePolicyId));
        if (policy == null) throw new SecurityException("No database policy is configured for this tenant");
        if (!policy.allowedStatementIds().contains(statementId)
                || !policy.allowedOperations().contains(operation)) {
            throw new SecurityException("Database statement or operation is not allowed by policy");
        }
        return new ResolvedDatabasePolicy(policy.tenantId(), policy.policyId(), policy.dataSource(),
                policy.allowedStatementIds(), policy.allowedOperations(),
                policy.maxFetchSize(), policy.maxRows(), policy.maxQueryTimeoutSeconds());
    }

    public record Policy(String tenantId, String policyId, DataSource dataSource,
            Set<String> allowedStatementIds,
            Set<DatabaseEndpointConfiguration.Operation> allowedOperations,
            int maxFetchSize, int maxRows, int maxQueryTimeoutSeconds) {
        public Policy {
            if (tenantId == null || tenantId.isBlank() || policyId == null || policyId.isBlank()) {
                throw new IllegalArgumentException("Tenant and policy identifiers must not be blank");
            }
            Objects.requireNonNull(dataSource, "dataSource");
            allowedStatementIds = Set.copyOf(Objects.requireNonNull(allowedStatementIds, "allowedStatementIds"));
            allowedOperations = Set.copyOf(Objects.requireNonNull(allowedOperations, "allowedOperations"));
            if (allowedStatementIds.isEmpty() || allowedStatementIds.stream().anyMatch(String::isBlank)) {
                throw new IllegalArgumentException("At least one statement ID must be allowed");
            }
            if (allowedOperations.isEmpty()) {
                throw new IllegalArgumentException("At least one operation must be allowed");
            }
            if (maxFetchSize < 1 || maxFetchSize > 10_000 || maxRows < 1 || maxRows > 1_000_000
                    || maxQueryTimeoutSeconds < 1 || maxQueryTimeoutSeconds > 300) {
                throw new IllegalArgumentException("Database policy limits are outside supported bounds");
            }
        }

        @Override
        public String toString() {
            return "Policy[tenantId=" + tenantId + ", policyId=" + policyId
                    + ", allowedStatementCount=" + allowedStatementIds.size()
                    + ", allowedOperations=" + allowedOperations + ", limits="
                    + maxFetchSize + "/" + maxRows + "/" + maxQueryTimeoutSeconds + "]";
        }
    }

    private record PolicyKey(String tenantId, String policyId) {
        private PolicyKey {
            if (tenantId == null || tenantId.isBlank() || policyId == null || policyId.isBlank()) {
                throw new IllegalArgumentException("Tenant and policy identifiers must not be blank");
            }
        }
    }
}
