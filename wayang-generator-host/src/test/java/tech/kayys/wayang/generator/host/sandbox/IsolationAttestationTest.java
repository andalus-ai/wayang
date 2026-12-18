package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IsolationAttestationTest {
    private static SandboxPolicy policy() {
        return new SandboxPolicy("oci", true, true, true, true, true,
                10_000, 512L * 1024 * 1024, 16, 128, 30_000, 1024 * 1024, 64 * 1024);
    }

    @Test
    void acceptsOnlyAttestationWithEveryRequiredControl() {
        IsolationAttestation valid = new IsolationAttestation("oci", "1.0",
                policy().sha256(), true, true, true, true, true);
        assertDoesNotThrow(() -> valid.requireSatisfies(policy()));
    }

    @Test
    void failsClosedWhenAnyControlIsMissingOrMechanismDiffers() {
        IsolationAttestation missingNetwork = new IsolationAttestation("oci", "1.0",
                "a".repeat(64), true, true, false, true, true);
        assertThrows(SecurityException.class, () -> missingNetwork.requireSatisfies(policy()));

        IsolationAttestation wrongMechanism = new IsolationAttestation("process", "1.0",
                "a".repeat(64), true, true, true, true, true);
        assertThrows(SecurityException.class, () -> wrongMechanism.requireSatisfies(policy()));
    }

    @Test
    void refusesPoliciesThatDoNotRequireAllMandatoryControls() {
        assertThrows(IllegalArgumentException.class, () -> new SandboxPolicy("oci",
                true, true, false, true, true, 100, 100, 1, 1, 100, 100, 100));
    }
}
