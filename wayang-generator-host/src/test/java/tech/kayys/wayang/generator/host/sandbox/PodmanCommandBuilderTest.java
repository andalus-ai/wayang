package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

class PodmanCommandBuilderTest {
    @TempDir Path temp;

    private Path executable() throws Exception {
        Path path = Files.writeString(temp.resolve("podman"), "binary");
        path.toFile().setExecutable(true);
        return path;
    }

    private Path directory(String name) throws Exception {
        return Files.createDirectory(temp.resolve(name));
    }

    private PodmanCommandBuilder.Configuration configuration() throws Exception {
        Path seccomp = Files.writeString(temp.resolve("seccomp.json"), "{}");
        return new PodmanCommandBuilder.Configuration(executable(),
                "registry.example/wayang/worker@sha256:" + "a".repeat(64),
                seccomp, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(seccomp))),
                10001, 10001, List.of());
    }

    private SandboxLaunchRequest request(List<String> digests) {
        SandboxPolicy policy = new SandboxPolicy("oci", true, true, true, true, true,
                10_000, 512L * 1024 * 1024, 16, 128, 30_000, 1024 * 1024,
                64 * 1024, 64L * 1024 * 1024);
        return new SandboxLaunchRequest(UUID.fromString("00000000-0000-0000-0000-000000000001"),
                1, "c".repeat(64), digests, policy);
    }

    @Test
    void buildsStableShellFreeCommandWithRequiredIsolationAndMountModes() throws Exception {
        String digest = "d".repeat(64);
        var packagePath = directory("package");
        var stagingPath = directory("staging");
        var request = request(List.of(digest));
        var builder = new PodmanCommandBuilder();

        List<String> args = builder.build(configuration(), request,
                List.of(new PodmanCommandBuilder.PackageMount(digest, packagePath)),
                new PodmanCommandBuilder.StagingMount(stagingPath, 32L * 1024 * 1024, true));

        assertEquals(executable().toAbsolutePath().normalize().toString(), args.get(0));
        assertTrue(args.contains("--network=none"));
        assertTrue(args.contains("--read-only"));
        assertTrue(args.contains("--cap-drop=all"));
        assertTrue(args.contains("--security-opt=no-new-privileges"));
        assertTrue(args.stream().anyMatch(arg -> arg.contains(",ro=true")));
        assertTrue(args.stream().anyMatch(arg -> arg.contains("dst=/work/staging,rw=true")));
        assertFalse(args.contains("sh"));
        assertFalse(args.stream().anyMatch(arg -> arg.startsWith("--env")));
        assertEquals(args, builder.build(configuration(), request,
                List.of(new PodmanCommandBuilder.PackageMount(digest, packagePath)),
                new PodmanCommandBuilder.StagingMount(stagingPath, 32L * 1024 * 1024, true)));
    }

    @Test
    void rejectsMutableImageReference() throws Exception {
        var c = configuration();
        assertThrows(IllegalArgumentException.class, () -> new PodmanCommandBuilder.Configuration(
                c.podmanExecutable(), "registry.example/worker:latest", c.seccompProfile(),
                c.seccompProfileSha256(), c.workerUid(), c.workerGid(), List.of()));
    }

    @Test
    void rejectsUnenforcedOrExcessiveStagingQuota() throws Exception {
        Path staging = directory("staging");
        assertThrows(IllegalArgumentException.class,
                () -> new PodmanCommandBuilder.StagingMount(staging, 1024, false));
        var builder = new PodmanCommandBuilder();
        assertThrows(IllegalArgumentException.class, () -> builder.build(configuration(),
                request(List.of("d".repeat(64))), List.of(new PodmanCommandBuilder.PackageMount(
                        "d".repeat(64), directory("package"))),
                new PodmanCommandBuilder.StagingMount(staging, 128L * 1024 * 1024, true)));
    }

    @Test
    void rejectsPackageDigestOrderMismatchAndMountOptionInjection() throws Exception {
        Path packagePath = directory("package");
        Path staging = directory("staging");
        var builder = new PodmanCommandBuilder();
        assertThrows(IllegalArgumentException.class, () -> builder.build(configuration(),
                request(List.of("d".repeat(64))), List.of(new PodmanCommandBuilder.PackageMount(
                        "e".repeat(64), packagePath)),
                new PodmanCommandBuilder.StagingMount(staging, 1024, true)));
        assertThrows(IllegalArgumentException.class,
                () -> new PodmanCommandBuilder.PackageMount("d".repeat(64), directory("bad,path")));
    }

    @Test
    void rejectsSymlinkedMountPathsAndRootWorkerIdentity() throws Exception {
        Path target = directory("target");
        Path link = temp.resolve("package-link");
        Files.createSymbolicLink(link, target);
        assertThrows(IllegalArgumentException.class,
                () -> new PodmanCommandBuilder.PackageMount("d".repeat(64), link));
        var c = configuration();
        assertThrows(IllegalArgumentException.class, () -> new PodmanCommandBuilder.Configuration(
                c.podmanExecutable(), c.workerImage(), c.seccompProfile(), c.seccompProfileSha256(),
                0, 10001, List.of()));
    }
}
