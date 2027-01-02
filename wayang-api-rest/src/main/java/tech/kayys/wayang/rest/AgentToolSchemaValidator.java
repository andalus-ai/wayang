package tech.kayys.wayang.rest;

import java.util.Map;

/**
 * Host-supplied JSON Schema validator. Production composition must bind a standards-compliant
 * validator; this is deliberately required rather than silently accepting unvalidated arguments.
 */
@FunctionalInterface
public interface AgentToolSchemaValidator {
    void validate(Map<String, Object> schema, byte[] jsonPayload, String location);
}
