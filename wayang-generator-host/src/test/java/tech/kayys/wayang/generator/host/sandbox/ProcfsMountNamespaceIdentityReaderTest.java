package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProcfsMountNamespaceIdentityReaderTest {
    private final ProcfsMountNamespaceIdentityReader reader = new ProcfsMountNamespaceIdentityReader();

    @Test
    void capturesAndRevalidatesCurrentProcessMountNamespaceOnLinux() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                System.getProperty("os.name", "").toLowerCase().contains("linux"));
        try (var root = java.nio.file.Files.newDirectoryStream(java.nio.file.Path.of("/"))) {
            org.junit.jupiter.api.Assumptions.assumeTrue(root instanceof java.nio.file.SecureDirectoryStream<?>);
        }

        long pid = ProcessHandle.current().pid();
        var inspector = reader.captureInspectorNamespace();
        var process = reader.capture(pid);
        assertEquals(pid, process.pid());
        assertTrue(process.startTimeTicks() > 0);
        assertDoesNotThrow(() -> reader.requireSameMountNamespace(inspector, process));
        assertDoesNotThrow(() -> reader.verifyStillBound(process));
    }

    @Test
    void rejectsDifferentNamespaceObjects() {
        var inspector = new ProcfsMountNamespaceIdentityReader.MountNamespaceIdentity(10, 100, "mnt:[1]");
        var process = new ProcfsMountNamespaceIdentityReader.MountNamespaceIdentity(11, 200, "mnt:[2]");
        assertThrows(SecurityException.class,
                () -> reader.requireSameMountNamespace(inspector, process));
    }

    @Test
    void rejectsInvalidPid() {
        assertThrows(IllegalArgumentException.class, () -> reader.capture(0));
        assertThrows(IllegalArgumentException.class, () -> reader.capture(-1));
    }
}
