package tech.kayys.wayang.generator.spi;

import java.util.List;
import java.util.Objects;

/** Immutable request. Configuration is canonical JSON and may contain secret references, never secret values. */
public record GenerationRequest(ModelSnapshot model, String targetId, byte[] configurationJson,
                                List<ArtifactDescriptor> availableArtifacts) {
    public GenerationRequest {
        Objects.requireNonNull(model, "model");
        if (targetId == null || !targetId.matches("[a-z][a-z0-9.-]{1,63}")) {
            throw new IllegalArgumentException("targetId must be a stable lowercase identifier");
        }
        configurationJson = Objects.requireNonNull(configurationJson, "configurationJson").clone();
        availableArtifacts = List.copyOf(Objects.requireNonNull(availableArtifacts, "availableArtifacts"));
    }

    @Override
    public byte[] configurationJson() {
        return configurationJson.clone();
    }
}
