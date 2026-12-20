package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IsolationAttestationTest {
    private static SandboxPolicy policy() {
        return new SandboxPolicy("oci", true, true, true, true, true,
                10_000, 512L * 1024 * 1024, 16, 128, 30_000, 1024 * 1024, 64 * 1024,
                64L * 1024 * 1024);
    }

    private static IsolationAttestation validEvidence(SandboxPolicy p) {
        return new IsolationAttestation("oci", "1.0", p.sha256(), true, true, true, true, true,
                "container-123", "a".repeat(64), 10_000, 512L * 1024 * 1024, 16, 128,
                32L * 1024 * 1024);
    }

    @Test
    void acceptsCompleteEvidenceWithinEveryRequiredCeiling() {
        assertDoesNotThrow(() -> validEvidence(policy()).requireSatisfies(policy()));
    }

    @Test
    void failsClosedWhenRuntimeEvidenceIsMissing() {
        SandboxPolicy p = policy();
        IsolationAttestation legacy = new IsolationAttestation("oci", "1.0",
                p.sha256(), true, true, true, true, true);
        assertThrows(SecurityException.class, () -> legacy.requireSatisfies(p));
    }

    @Test
    void failsClosedWhenAControlOrMechanismDiffers() {
        SandboxPolicy p = policy();
        IsolationAttestation missingNetwork = new IsolationAttestation("oci", "1.0",
                "a".repeat(64), true, true, false, true, true);
        assertThrows(SecurityException.class, () -> missingNetwork.requireSatisfies(p));

        IsolationAttestation wrongMechanism = new IsolationAttestation("process", "1.0",
                p.sha256(), true, true, true, true, true, "container-123", "a".repeat(64),
                10_000, 512L * 1024 * 1024, 16, 128, 32L * 1024 * 1024);
        assertThrows(SecurityException.class, () -> wrongMechanism.requireSatisfies(p));
    }

    @Test
    void rejectsWritableStorageAndOtherResourceLimitsAbovePolicy() {
        SandboxPolicy p = policy();
        IsolationAttestation tooMuchStorage = new IsolationAttestation("oci", "1.0",
                p.sha256(), true, true, true, true, true, "container-123", "a".repeat(64),
                10_000, 512L * 1024 * 1024, 16, 128, p.maxWritableBytes() + 1);
        assertThrows(SecurityException.class, () -> tooMuchStorage.requireSatisfies(p));

        IsolationAttestation tooMuchMemory = new IsolationAttestation("oci", "1.0",
                p.sha256(), true, true, true, true, true, "container-123", "a".repeat(64),
                10_000, p.maxMemoryBytes() + 1, 16, 128, 1024);
        assertThrows(SecurityException.class, () -> tooMuchMemory.requireSatisfies(p));
    }

    @Test
    void rejectsMalformedImageDigest() {
        SandboxPolicy p = policy();
        assertThrows(IllegalArgumentException.class, () -> new IsolationAttestation("oci", "1.0",
                p.sha256(), true, true, true, true, true, "container-123", "latest",
                10_000, 512L * 1024 * 1024, 16, 128, 1024));
    }

    @Test
    void refusesPoliciesThatDoNotRequireAllMandatoryControls() {
        assertThrows(IllegalArgumentException.class, () -> new SandboxPolicy("oci",
                true, true, false, true, true, 100, 100, 1, 1, 100, 100, 100));
    }

    @Test
    void compatibilityConstructorUsesBoundedWritableStorageDefault() {
        SandboxPolicy p = new SandboxPolicy("oci", true, true, true, true, true,
                10_000, 512L * 1024 * 1024, 16, 128, 30_000, 1024 * 1024, 64 * 1024);
        assertEquals(64L * 1024 * 1024, p.maxWritableBytes());
    }
}
