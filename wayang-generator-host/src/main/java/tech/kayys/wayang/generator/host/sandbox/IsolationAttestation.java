package tech.kayys.wayang.generator.host.sandbox;

import java.util.Objects;

/** Evidence reported by the trusted launcher about controls actually applied to a session. */
public record IsolationAttestation(
        String mechanism,
        String backendVersion,
        String effectivePolicySha256,
        boolean unprivilegedIdentity,
        boolean readOnlyRootFilesystem,
        boolean networkDisabled,
        boolean noHostCredentials,
        boolean dedicatedWritableStaging) {

    public IsolationAttestation {
        Objects.requireNonNull(mechanism, "mechanism");
        Objects.requireNonNull(backendVersion, "backendVersion");
        Objects.requireNonNull(effectivePolicySha256, "effectivePolicySha256");
        if (!mechanism.matches("[a-z][a-z0-9.-]{1,63}") || backendVersion.isBlank()
                || !effectivePolicySha256.matches("[a-f0-9]{64}")) {
            throw new IllegalArgumentException("Invalid isolation attestation identity or policy digest");
        }
    }

    /** Fails closed unless the backend reports every mandatory control and matching mechanism. */
    public void requireSatisfies(SandboxPolicy required) {
        Objects.requireNonNull(required, "required");
        if (!effectivePolicySha256.equals(required.sha256()) || !mechanism.equals(required.mechanism())
                || !unprivilegedIdentity || !readOnlyRootFilesystem || !networkDisabled
                || !noHostCredentials || !dedicatedWritableStaging) {
            throw new SecurityException("Sandbox backend did not attest every required isolation control");
        }
    }
}
