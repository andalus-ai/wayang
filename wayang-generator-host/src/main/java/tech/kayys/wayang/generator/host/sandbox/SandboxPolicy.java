package tech.kayys.wayang.generator.host.sandbox;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Required isolation controls for one provider execution. A launcher must attest to
 * effective controls; a request for controls is not evidence that they were applied.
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
        int maxDiagnosticBytes,
        long maxWritableBytes) {

    /** Compatibility constructor; older callers receive a conservative 64 MiB writable ceiling. */
    public SandboxPolicy(String mechanism, boolean unprivilegedIdentity, boolean readOnlyRootFilesystem,
            boolean networkDisabled, boolean noHostCredentials, boolean dedicatedWritableStaging,
            long maxCpuMillis, long maxMemoryBytes, int maxProcesses, int maxOpenFiles,
            long maxWallClockMillis, int maxFrameBytes, int maxDiagnosticBytes) {
        this(mechanism, unprivilegedIdentity, readOnlyRootFilesystem, networkDisabled, noHostCredentials,
                dedicatedWritableStaging, maxCpuMillis, maxMemoryBytes, maxProcesses, maxOpenFiles,
                maxWallClockMillis, maxFrameBytes, maxDiagnosticBytes, 64L * 1024 * 1024);
    }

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
                || maxWallClockMillis <= 0 || maxFrameBytes <= 0 || maxDiagnosticBytes <= 0
                || maxWritableBytes <= 0) {
            throw new IllegalArgumentException("Sandbox resource and protocol limits must be positive");
        }
    }

    /** Stable digest of every required policy field, including writable-storage quota. */
    public String sha256() {
        String canonical = String.join("\n",
                mechanism, Boolean.toString(unprivilegedIdentity),
                Boolean.toString(readOnlyRootFilesystem), Boolean.toString(networkDisabled),
                Boolean.toString(noHostCredentials), Boolean.toString(dedicatedWritableStaging),
                Long.toString(maxCpuMillis), Long.toString(maxMemoryBytes),
                Integer.toString(maxProcesses), Integer.toString(maxOpenFiles),
                Long.toString(maxWallClockMillis), Integer.toString(maxFrameBytes),
                Integer.toString(maxDiagnosticBytes), Long.toString(maxWritableBytes));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", impossible);
        }
    }
}
