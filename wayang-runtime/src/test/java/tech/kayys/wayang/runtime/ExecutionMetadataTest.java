package tech.kayys.wayang.runtime;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ExecutionMetadataTest {

    @Test
    void extractsOnlyReservedOperationalVariables() {
        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put(ExecutionMetadata.TENANT_VARIABLE, " tenant-a ");
        variables.put(ExecutionMetadata.ENVIRONMENT_VARIABLE, "production");
        variables.put(ExecutionMetadata.CORRELATION_ID_VARIABLE, "corr-123");
        variables.put(ExecutionMetadata.IDEMPOTENCY_KEY_VARIABLE, "idem-456");
        variables.put("password", "must-not-be-promoted");
        variables.put("business.payload", Map.of("account", "123"));

        ExecutionMetadata metadata = ExecutionMetadata.fromVariables(variables);

        assertEquals("tenant-a", metadata.tenantId());
        assertEquals("production", metadata.environment());
        assertEquals("corr-123", metadata.correlationId());
        assertEquals("idem-456", metadata.idempotencyKey());
        assertTrue(metadata.attributes().isEmpty());
        assertFalse(metadata.attributes().containsKey("password"));
    }

    @Test
    void treatsMissingAndBlankReservedVariablesAsAbsent() {
        ExecutionMetadata metadata = ExecutionMetadata.fromVariables(Map.of(
                ExecutionMetadata.TENANT_VARIABLE, "  ",
                ExecutionMetadata.CORRELATION_ID_VARIABLE, "corr"));

        assertNull(metadata.tenantId());
        assertNull(metadata.environment());
        assertEquals("corr", metadata.correlationId());
        assertNull(metadata.idempotencyKey());
    }

    @Test
    void rejectsMalformedReservedVariableTypes() {
        assertThrows(IllegalArgumentException.class, () -> ExecutionMetadata.fromVariables(
                Map.of(ExecutionMetadata.TENANT_VARIABLE, 42)));
    }

    @Test
    void attributesAreDefensivelyCopiedAndImmutable() {
        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("source", "studio");
        ExecutionMetadata metadata = new ExecutionMetadata(null, null, null, null, attributes);
        attributes.put("source", "mutated");

        assertEquals("studio", metadata.attributes().get("source"));
        assertThrows(UnsupportedOperationException.class,
                () -> metadata.attributes().put("another", "value"));
    }
}