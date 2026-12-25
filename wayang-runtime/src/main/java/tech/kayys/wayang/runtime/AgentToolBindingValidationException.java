package tech.kayys.wayang.runtime;

import java.util.List;

/** Raised when an agent cannot be safely published with its current tool bindings. */
public final class AgentToolBindingValidationException extends IllegalArgumentException {
    private final String agentId;
    private final List<AgentToolBindingValidator.Violation> violations;

    public AgentToolBindingValidationException(String agentId,
            List<AgentToolBindingValidator.Violation> violations) {
        super("Agent '" + agentId + "' has " + violations.size() + " invalid tool binding(s): "
                + violations.stream().map(v -> v.toolName() + "[" + v.code() + "]").toList());
        this.agentId = agentId;
        this.violations = List.copyOf(violations);
    }

    public String agentId() {
        return agentId;
    }

    public List<AgentToolBindingValidator.Violation> violations() {
        return violations;
    }
}
