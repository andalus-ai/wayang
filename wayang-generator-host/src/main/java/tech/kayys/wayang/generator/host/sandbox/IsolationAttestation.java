package tech.kayys.wayang.generator.host.sandbox;

import java.util.Objects;

/**
 * Evidence reported by the trusted launcher about controls actually applied to a session.
 * Unknown evidence is represented explicitly and never satisfies a required policy.
 */
public record IsolationAttestation(
        String mechanism,
        String backendVersion,
        String effectivePolicySha256,
        boolean unprivilegedIdentity,
        boolean readOnlyRootFilesystem,
        boolean networkDisabled,
        boolean noHostCredentials,
        boolean dedicatedWritableStaging,
        String containerId,
        String imageSha256,
        long effectiveCpuMillis,
        long effectiveMemoryBytes,
        int effectiveProcesses,
        int effectiveOpenFiles,
        long effectiveWritableBytes) {

    /**
     * Source-compatible constructor for legacy adapters. Missing runtime evidence is
     * intentionally recorded as unknown and will fail requireSatisfies.
     */
    public IsolationAttestation(String mechanism, String backendVersion, String effectivePolicySha256,
            boolean unprivilegedIdentity, boolean readOnlyRootFilesystem, boolean networkDisabled,
            boolean noHostCredentials, boolean dedicatedWritableStaging) {
        this(mechanism, backendVersion, effectivePolicySha256, unprivilegedIdentity,
                readOnlyRootFilesystem, networkDisabled, noHostCredentials, dedicatedWritableStaging,
                "", "", 0, 0, 0, 0, 0);
    }

    public IsolationAttestation {
        Objects.requireNonNull(mechanism, "mechanism");
        Objects.requireNonNull(backendVersion, "backendVersion");
        Objects.requireNonNull(effectivePolicySha256, "effectivePolicySha256");
        Objects.requireNonNull(containerId, "containerId");
        Objects.requireNonNull(imageSha256, "imageSha256");
        if (!mechanism.matches("[a-z][a-z0-9.-]{1,63}") || backendVersion.isBlank()
                || !effectivePolicySha256.matches("[a-f0-9]{64}")) {
            throw new IllegalArgumentException("Invalid isolation attestation identity or policy digest");
        }
        if (containerId.isEmpty() != imageSha256.isEmpty()
                || (!imageSha256.isEmpty() && !imageSha256.matches("[a-f0-9]{64}"))
                || effectiveCpuMillis < 0 || effectiveMemoryBytes < 0 || effectiveProcesses < 0
                || effectiveOpenFiles < 0 || effectiveWritableBytes < 0) {
            throw new IllegalArgumentException("Invalid or incomplete runtime evidence");
        }
    }

    /** Fails closed unless every mandatory control and effective resource ceiling is proven. */
    public void requireSatisfies(SandboxPolicy required) {
        Objects.requireNonNull(required, "required");
        if (!effectivePolicySha256.equals(required.sha256()) || !mechanism.equals(required.mechanism())
                || !unprivilegedIdentity || !readOnlyRootFilesystem || !networkDisabled
                || !noHostCredentials || !dedicatedWritableStaging
                || containerId.isBlank() || !imageSha256.matches("[a-f0-9]{64}")
                || effectiveCpuMillis <= 0 || effectiveCpuMillis > required.maxCpuMillis()
                || effectiveMemoryBytes <= 0 || effectiveMemoryBytes > required.maxMemoryBytes()
                || effectiveProcesses <= 0 || effectiveProcesses > required.maxProcesses()
                || effectiveOpenFiles <= 0 || effectiveOpenFiles > required.maxOpenFiles()
                || effectiveWritableBytes <= 0 || effectiveWritableBytes > required.maxWritableBytes()) {
            throw new SecurityException("Sandbox backend did not attest every required isolation control and resource ceiling");
        }
    }
}
