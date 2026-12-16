package tech.kayys.wayang.generator.spi;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Deterministic provider-specific plan. payload is provider-owned canonical JSON, not executable code. */
public record ProviderPlan(ProviderIdentity provider, String targetId, byte[] payload,
                           List<PlannedOutput> outputs) {
    public ProviderPlan {
        Objects.requireNonNull(provider, "provider");
        if (targetId == null || !targetId.matches("[a-z][a-z0-9.-]{1,63}")) {
            throw new IllegalArgumentException("targetId must be a stable lowercase identifier");
        }
        payload = Objects.requireNonNull(payload, "payload").clone();
        outputs = List.copyOf(Objects.requireNonNull(outputs, "outputs"));
        var paths = new HashSet<String>();
        for (PlannedOutput output : outputs) {
            if (!paths.add(output.relativePath())) {
                throw new IllegalArgumentException("Duplicate planned output path: " + output.relativePath());
            }
        }
    }

    @Override
    public byte[] payload() {
        return payload.clone();
    }
}
