package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class PodmanRuntimePreflightTest {
    @TempDir
    Path temp;

    @Test
    void acceptsOnlyNonRootLinuxWithCgroupV2AndExecutable() throws Exception {
        Path binary = executable("podman");
        Path cgroup = Files.createDirectory(temp.resolve("cgroup"));
        Files.createFile(cgroup.resolve("cgroup.controllers"));

        PodmanRuntimePreflight.Readiness readiness =
                PodmanRuntimePreflight.inspect("Linux", 1000, binary, cgroup);

        assertEquals(binary.toAbsolutePath().normalize(), readiness.executable());
        assertEquals(cgroup.toAbsolutePath().normalize(), readiness.cgroupRoot());
        assertEquals(1000, readiness.hostUid());
    }

    @Test
    void rejectsNonLinuxHost() throws Exception {
        Path binary = executable("podman");
        Path cgroup = cgroupV2();

        assertThrows(IOException.class,
                () -> PodmanRuntimePreflight.inspect("Mac OS X", 501, binary, cgroup));
    }

    @Test
    void rejectsRootIdentity() throws Exception {
        Path binary = executable("podman");
        Path cgroup = cgroupV2();

        assertThrows(IOException.class,
                () -> PodmanRuntimePreflight.inspect("Linux", 0, binary, cgroup));
    }

    @Test
    void rejectsMissingCgroupV2ControllerFile() throws Exception {
        Path binary = executable("podman");
        Path cgroup = Files.createDirectory(temp.resolve("empty-cgroup"));

        assertThrows(IOException.class,
                () -> PodmanRuntimePreflight.inspect("Linux", 1000, binary, cgroup));
    }

    @Test
    void rejectsSymlinkedRuntimeExecutable() throws Exception {
        Path actual = executable("podman-real");
        Path link = temp.resolve("podman-link");
        Files.createSymbolicLink(link, actual);
        Path cgroup = cgroupV2();

        assertThrows(IOException.class,
                () -> PodmanRuntimePreflight.inspect("Linux", 1000, link, cgroup));
    }

    @Test
    void rejectsNonExecutableRuntimeFile() throws Exception {
        Path binary = temp.resolve("podman-not-executable");
        Files.writeString(binary, "not executable");
        Path cgroup = cgroupV2();

        assertThrows(IOException.class,
                () -> PodmanRuntimePreflight.inspect("Linux", 1000, binary, cgroup));
    }

    private Path executable(String name) throws IOException {
        Path binary = temp.resolve(name);
        Files.writeString(binary, "#!/bin/sh\nexit 0\n");
        try {
            Files.setPosixFilePermissions(binary, java.util.Set.of(
                    java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                    java.nio.file.attribute.PosixFilePermission.OWNER_WRITE,
                    java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE));
        } catch (UnsupportedOperationException ignored) {
            if (!binary.toFile().setExecutable(true, true)) {
                throw new IOException("Unable to make test executable");
            }
        }
        return binary;
    }

    private Path cgroupV2() throws IOException {
        Path cgroup = Files.createDirectory(temp.resolve("cgroup-v2"));
        Files.createFile(cgroup.resolve("cgroup.controllers"));
        return cgroup;
    }
}
