package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ProcfsProcessIdentityReaderTest {
    private final ProcfsProcessIdentityReader reader = new ProcfsProcessIdentityReader();

    @Test
    void capturesAndRevalidatesCurrentProcessIdentityOnLinux() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                System.getProperty("os.name", "").toLowerCase().contains("linux"));
        try (var root = Files.newDirectoryStream(Path.of("/"))) {
            org.junit.jupiter.api.Assumptions.assumeTrue(root instanceof java.nio.file.SecureDirectoryStream<?>);
        }

        long pid = ProcessHandle.current().pid();
        var identity = reader.capture(pid);
        assertEquals(pid, identity.pid());
        assertTrue(identity.startTimeTicks() > 0);
        assertDoesNotThrow(() -> reader.verifyUnchanged(identity));
    }

    @Test
    void bindsOnlyExactRunningContainerAndHostPid() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                System.getProperty("os.name", "").toLowerCase().contains("linux"));
        try (var root = Files.newDirectoryStream(Path.of("/"))) {
            org.junit.jupiter.api.Assumptions.assumeTrue(root instanceof java.nio.file.SecureDirectoryStream<?>);
        }

        long pid = ProcessHandle.current().pid();
        String id = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        var state = new PodmanInspectParser.ContainerState(true, "running", pid, 0L, "/user.slice/libpod-" + id + ".scope");
        var host = new PodmanInspectParser.HostConfiguration(
                "none", true, false, "private", "private", "private", "private",
                List.of("ALL"), List.of("no-new-privileges"), 512L * 1024 * 1024, 128L);
        var document = new PodmanInspectParser.ContainerDocument(id, "sha256:image", "worker:latest",
                state, host, List.of());
        var verifier = new PodmanContainerIdentityVerifier();
        var bound = verifier.bind(id.toUpperCase(), document, reader);
        assertEquals(pid, bound.pid());
        assertDoesNotThrow(() -> verifier.verifyStillBound(bound, document, reader));

        var other = new PodmanInspectParser.ContainerDocument(
                "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789",
                "sha256:image", "worker:latest", state, host, List.of());
        assertThrows(IllegalStateException.class, () -> verifier.verifyStillBound(bound, other, reader));
        assertThrows(IllegalArgumentException.class, () -> verifier.bind(
                "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789", document, reader));
    }

    @Test
    void rejectsStoppedOrPidlessContainer() throws Exception {
        long pid = ProcessHandle.current().pid();
        String id = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        var host = new PodmanInspectParser.HostConfiguration(
                "none", true, false, "private", "private", "private", "private",
                List.of(), List.of(), 1L, 1L);
        var stopped = new PodmanInspectParser.ContainerDocument(id, null, null,
                new PodmanInspectParser.ContainerState(false, "exited", 0L, 0L, null), host, List.of());
        assertThrows(IllegalStateException.class,
                () -> new PodmanContainerIdentityVerifier().bind(id, stopped, reader));
    }
}
