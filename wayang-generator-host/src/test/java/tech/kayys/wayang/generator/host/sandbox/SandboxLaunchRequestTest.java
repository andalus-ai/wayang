package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SandboxLaunchRequestTest {
    private static SandboxPolicy policy() {
        return new SandboxPolicy("oci", true, true, true, true, true,
                10_000, 512L * 1024 * 1024, 16, 128, 30_000, 1024 * 1024, 64 * 1024);
    }

    @Test
    void acceptsDigestOnlyLaunchInputsAndCopiesPackageList() {
        var packages = new java.util.ArrayList<>(List.of("a".repeat(64)));
        var request = new SandboxLaunchRequest(UUID.randomUUID(), 1, "b".repeat(64), packages, policy());
        packages.add("c".repeat(64));
        assertEquals(1, request.verifiedPackageSha256().size());
    }

    @Test
    void rejectsInvalidAndDuplicatePackageDigests() {
        assertThrows(IllegalArgumentException.class, () -> new SandboxLaunchRequest(
                UUID.randomUUID(), 1, "b".repeat(64), List.of("not-a-digest"), policy()));
        assertThrows(IllegalArgumentException.class, () -> new SandboxLaunchRequest(
                UUID.randomUUID(), 1, "b".repeat(64), List.of("a".repeat(64), "a".repeat(64)), policy()));
    }

    @Test
    void policyDigestChangesWhenAnyResourceLimitChanges() {
        SandboxPolicy original = policy();
        SandboxPolicy changed = new SandboxPolicy("oci", true, true, true, true, true,
                10_001, 512L * 1024 * 1024, 16, 128, 30_000, 1024 * 1024, 64 * 1024);
        assertNotEquals(original.sha256(), changed.sha256());
        assertEquals(original.sha256(), policy().sha256());
    }
}
