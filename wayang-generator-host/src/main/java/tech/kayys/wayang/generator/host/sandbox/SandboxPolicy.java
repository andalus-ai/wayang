package tech.kayys.wayang.generator.host.sandbox;

import java.util.Objects;\nimport java.nio.charset.StandardCharsets;\nimport java.security.MessageDigest;\nimport java.security.NoSuchAlgorithmException;\nimport java.util.HexFormat;

/**
 * Required isolation controls for one provider execution. A launcher must attest to
 * the effective controls; a request for controls is not evidence that they were applied.
 */
public record SandboxPolicy(
        String mechanism,
        boolean unprivilegedIdentity,
        boolean readOnlyRootFilesystem,
        boolean networkDisabled,
        boolean noHostCredentials,
        boolean dedicatedWritableStaging,
        long maxCpuMillis,
        long maxMemoryBytes,
        int maxProcesses,
        int maxOpenFiles,
        long maxWallClockMillis,
        int maxFrameBytes,
        int maxDiagnosticBytes) {

    public SandboxPolicy {
        Objects.requireNonNull(mechanism, "mechanism");
        if (!mechanism.matches("[a-z][a-z0-9.-]{1,63}")) {
            throw new IllegalArgumentException("mechanism must be a stable lowercase identifier");
        }
        if (!unprivilegedIdentity || !readOnlyRootFilesystem || !networkDisabled
                || !noHostCredentials || !dedicatedWritableStaging) {
            throw new IllegalArgumentException("All mandatory sandbox controls must be required");
        }
        if (maxCpuMillis <= 0 || maxMemoryBytes <= 0 || maxProcesses <= 0 || maxOpenFiles <= 0
                || maxWallClockMillis <= 0 || maxFrameBytes <= 0 || maxDiagnosticBytes <= 0) {
            throw new IllegalArgumentException("Sandbox resource and protocol limits must be positive");
        }
    }
}
