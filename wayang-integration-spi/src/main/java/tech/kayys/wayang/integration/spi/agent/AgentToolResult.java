package tech.kayys.wayang.integration.spi.agent;

import java.util.Map;
import java.util.Objects;

/** Opaque result envelope; serialization and model-facing formatting belong to the consuming agent adapter. */
public record AgentToolResult(String outcome, Map<String, String> metadata, byte[] output) {
    public AgentToolResult {
        Objects.requireNonNull(outcome, "outcome");
        if (outcome.isBlank()) throw new IllegalArgumentException("outcome must not be blank");
        metadata = Map.copyOf(Objects.requireNonNull(metadata, "metadata"));
        output = Objects.requireNonNull(output, "output").clone();
    }

    @Override public byte[] output() { return output.clone(); }
}
