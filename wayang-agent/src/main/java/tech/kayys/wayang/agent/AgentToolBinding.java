package tech.kayys.wayang.agent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Immutable reference from an agent tool to one exact connector operation and a named connection.
 *
 * <p>Persist this reference under {@code tool.config.binding}. It contains identifiers only;
 * credentials and provider tokens must remain in the connection/secret services.</p>
 */
public record AgentToolBinding(String toolName, String connectorType, String operationId,
        String operationVersion, String connectionRef) {
    private static final Pattern CONNECTOR_TYPE = Pattern.compile("[a-z][a-z0-9-]{0,63}");
    private static final Pattern OPERATION_ID = Pattern.compile("[a-z][a-z0-9]*(?:[._-][a-z0-9]+)*");
    private static final Pattern CONNECTION_REF = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:/-]{0,127}");

    public AgentToolBinding {
        toolName = required(toolName, "toolName");
        connectorType = required(connectorType, "connectorType");
        operationId = required(operationId, "operationId");
        operationVersion = required(operationVersion, "operationVersion");
        connectionRef = required(connectionRef, "connectionRef");
        if (!CONNECTOR_TYPE.matcher(connectorType).matches()) {
            throw new AgentSpecException("Tool binding connectorType is invalid: " + connectorType);
        }
        if (!OPERATION_ID.matcher(operationId).matches() || operationId.length() > 128) {
            throw new AgentSpecException("Tool binding operationId is invalid: " + operationId);
        }
        if (operationVersion.length() > 128) {
            throw new AgentSpecException("Tool binding operationVersion must be at most 128 characters");
        }
        if (!CONNECTION_REF.matcher(connectionRef).matches()) {
            throw new AgentSpecException("Tool binding connectionRef is invalid: " + connectionRef);
        }
    }

    /** Returns empty for legacy/unbound tools; malformed explicit bindings are definition errors. */
    public static Optional<AgentToolBinding> from(AgentSpec.Tool tool) {
        if (!tool.config().containsKey("binding")) return Optional.empty();
        Object raw = tool.config().get("binding");
        if (raw == null) {
            throw new AgentSpecException("Tool '" + tool.name() + "': config.binding must be an object");
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new AgentSpecException("Tool '" + tool.name() + "': config.binding must be an object");
        }
        Map<String, String> fields = new LinkedHashMap<>();
        map.forEach((key, value) -> {
            if (!(key instanceof String name) || !(value instanceof String text)) {
                throw new AgentSpecException("Tool '" + tool.name() + "': binding fields must be string keys and values");
            }
            if (!name.equals("operationId") && !name.equals("operationVersion") && !name.equals("connectionRef")) {
                throw new AgentSpecException("Tool '" + tool.name() + "': unknown binding field '" + name + "'");
            }
            fields.put(name, text);
        });
        if (tool.type() == null || tool.type().isBlank()) {
            throw new AgentSpecException("Tool '" + tool.name() + "': a connector type is required for an explicit binding");
        }
        return Optional.of(new AgentToolBinding(tool.name(), tool.type(),
                fields.get("operationId"), fields.get("operationVersion"), fields.get("connectionRef")));
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank() || !value.equals(value.trim())) {
            throw new AgentSpecException("Tool binding " + field + " must be a non-blank, trimmed value");
        }
        return value;
    }
}
