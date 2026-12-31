package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SecureCgroupV2ReaderTest {
    @TempDir
    Path temporaryDirectory;

    private final SecureCgroupV2Reader reader = new SecureCgroupV2Reader();

    @Test
    void readsAllControlsThroughSecureDirectoryHandles() throws IOException {
        assumeSecureDirectoryStreams();
        Path mount = Files.createDirectory(temporaryDirectory.toRealPath().resolve("cgroup"));
        Path target = Files.createDirectories(mount.resolve("user.slice/container.scope"));
        writeControls(target);

        var values = reader.read(resolution(mount, target));

        assertEquals("150000 100000\n", values.cpuMax());
        assertEquals("536870912\n", values.memoryMax());
        assertEquals("128\n", values.pidsMax());
    }

    @Test
    void rejectsSymlinkedCgroupDirectoryComponent() throws IOException {
        assumeSecureDirectoryStreams();
        Path mount = Files.createDirectory(temporaryDirectory.resolve("cgroup"));
        Path outside = Files.createDirectories(temporaryDirectory.resolve("outside/container.scope"));
        writeControls(outside);
        Files.createSymbolicLink(mount.resolve("redirect"), outside.getParent());

        var resolution = resolution(mount, mount.resolve("redirect/container.scope"));
        assertThrows(IllegalArgumentException.class, () -> reader.read(resolution));
    }

    @Test
    void rejectsSymlinkedControlFile() throws IOException {
        assumeSecureDirectoryStreams();
        Path mount = Files.createDirectory(temporaryDirectory.resolve("cgroup"));
        Path target = Files.createDirectories(mount.resolve("container.scope"));
        Files.writeString(target.resolve("cpu.max"), "150000 100000\n");
        Files.writeString(target.resolve("memory.max"), "536870912\n");
        Files.writeString(temporaryDirectory.resolve("pids.outside"), "128\n");
        Files.createSymbolicLink(target.resolve("pids.max"), temporaryDirectory.resolve("pids.outside"));

        assertThrows(IllegalArgumentException.class, () -> reader.read(resolution(mount, target)));
    }

    @Test
    void rejectsResolvedPathOutsideMountPoint() throws IOException {
        assumeSecureDirectoryStreams();
        Path mount = Files.createDirectory(temporaryDirectory.resolve("cgroup"));
        Path outside = Files.createDirectories(temporaryDirectory.resolve("outside"));
        assertThrows(IllegalArgumentException.class, () -> reader.read(resolution(mount, outside)));
    }

    private static CgroupV2PathResolver.Resolution resolution(Path mount, Path target) {
        return new CgroupV2PathResolver.Resolution(
                1, Path.of("/"), mount, Path.of("/worker/container.scope"), target);
    }

    private static void writeControls(Path target) throws IOException {
        Files.writeString(target.resolve("cpu.max"), "150000 100000\n");
        Files.writeString(target.resolve("memory.max"), "536870912\n");
        Files.writeString(target.resolve("pids.max"), "128\n");
    }

    private static void assumeSecureDirectoryStreams() throws IOException {
        try (var root = Files.newDirectoryStream(Path.of("/"))) {
            org.junit.jupiter.api.Assumptions.assumeTrue(root instanceof java.nio.file.SecureDirectoryStream<?>);
        }
    }
}
