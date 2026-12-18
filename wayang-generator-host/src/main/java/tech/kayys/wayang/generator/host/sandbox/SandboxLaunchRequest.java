package tech.kayys.wayang.generator.host.sandbox;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Opaque launch metadata. It intentionally contains digests and identifiers, not host
 * filesystem paths, credentials, environment maps or arbitrary executable commands.
 */
public record SandboxLaunchRequest(
        UUID attemptId,
        int protocolVersion,
        String planSha256,
        List<String> verifiedPackageSha256,
        SandboxPolicy policy) {

    public SandboxLaunchRequest {
        Objects.requireNonNull(attemptId, "attemptId");
        Objects.requireNonNull(planSha256, "planSha256");
        Objects.requireNonNull(verifiedPackageSha256, "verifiedPackageSha256");
        Objects.requireNonNull(policy, "policy");
        if (protocolVersion <= 0 || protocolVersion > 0xFFFF || !planSha256.matches("[a-f0-9]{64}")) {
            throw new IllegalArgumentException("Invalid protocol version or plan digest");
        }
        verifiedPackageSha256 = List.copyOf(verifiedPackageSha256);
        if (verifiedPackageSha256.isEmpty()
                || verifiedPackageSha256.stream().anyMatch(d -> d == null || !d.matches("[a-f0-9]{64}"))
                || verifiedPackageSha256.stream().distinct().count() != verifiedPackageSha256.size()) {
            throw new IllegalArgumentException("Verified package digests must be non-empty, unique SHA-256 values");
        }
    }
}
