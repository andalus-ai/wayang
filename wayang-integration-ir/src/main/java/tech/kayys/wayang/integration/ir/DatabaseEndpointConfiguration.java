package tech.kayys.wayang.integration.ir;

import java.util.Objects;
import java.util.regex.Pattern;

/** Database endpoint contract. SQL text is administrator-owned and selected by statementId. */
public record DatabaseEndpointConfiguration(String dataSourcePolicyId, String statementId,
        Operation operation, int fetchSize, int maxRows, int queryTimeoutSeconds) {
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");
    public enum Operation { SELECT, EXECUTE }
    public DatabaseEndpointConfiguration {
        Objects.requireNonNull(dataSourcePolicyId, "dataSourcePolicyId");
        Objects.requireNonNull(statementId, "statementId");
        Objects.requireNonNull(operation, "operation");
        if (!ID.matcher(dataSourcePolicyId).matches() || !ID.matcher(statementId).matches())
            throw new IllegalArgumentException("Database policy and statement IDs must be identifiers, not connection strings or SQL");
        if (fetchSize < 1 || fetchSize > 10_000) throw new IllegalArgumentException("fetchSize must be between 1 and 10000");
        if (maxRows < 1 || maxRows > 1_000_000) throw new IllegalArgumentException("maxRows must be between 1 and 1000000");
        if (queryTimeoutSeconds < 1 || queryTimeoutSeconds > 300) throw new IllegalArgumentException("queryTimeoutSeconds must be between 1 and 300");
    }
}
