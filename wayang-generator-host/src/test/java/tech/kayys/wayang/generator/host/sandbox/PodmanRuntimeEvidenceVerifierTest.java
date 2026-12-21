package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PodmanRuntimeEvidenceVerifierTest {
    @TempDir Path temp;

    private record Fixture(
            SandboxLaunchRequest request,
            PodmanCommandBuilder.Configuration configuration,
            PodmanCommandBuilder.PackageMount packageMount,
            PodmanCommandBuilder.StagingMount staging,
            PodmanRuntimeEvidenceVerifier.RuntimeObservation observation) {}

    private Fixture fixture() throws Exception {
        Path podman = Files.writeString(temp.resolve("podman"), "podman");
        podman.toFile().setExecutable(true);
        Path seccomp = Files.writeString(temp.resolve("seccomp.json"), "{}");
        String seccompDigest = sha256(Files.readAllBytes(seccomp));
        String imageDigest = "a".repeat(64);
        var configuration = new PodmanCommandBuilder.Configuration(
                podman, "registry.example/worker@sha256:" + imageDigest,
                seccomp, seccompDigest, 10001, 10001, List.of());
        Path packagePath = Files.createDirectory(temp.resolve("package"));
        Path stagingPath = Files.createDirectory(temp.resolve("staging"));
        String packageDigest = "d".repeat(64);
        var packageMount = new PodmanCommandBuilder.PackageMount(packageDigest, packagePath);
        var staging = new PodmanCommandBuilder.StagingMount(stagingPath, 32L * 1024 * 1024, true);
        var policy = new SandboxPolicy("oci", true, true, true, true, true,
                10_000, 512L * 1024 * 1024, 16, 128, 30_000, 1024 * 1024,
                64 * 1024, 64L * 1024 * 1024);
        var request = new SandboxLaunchRequest(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                1, "c".repeat(64), List.of(packageDigest), policy);
        var observation = new PodmanRuntimeEvidenceVerifier.RuntimeObservation(
                "abcdef0123456789", imageDigest, true, true, false, false, false,
                "none", true, true, true, seccompDigest,
                9_000, 256L * 1024 * 1024, 12, 100, 16L * 1024 * 1024,
                List.of(
                        new PodmanRuntimeEvidenceVerifier.MountObservation(
                                packagePath, "/opt/wayang/worker/packages/0", true),
                        new PodmanRuntimeEvidenceVerifier.MountObservation(
                                stagingPath, "/work/staging", false)));
        return new Fixture(request, configuration, packageMount, staging, observation);
    }

    @Test
    void convertsCompleteRuntimeObservationToPolicyBoundAttestation() throws Exception {
        Fixture f = fixture();
        var attestation = new PodmanRuntimeEvidenceVerifier().verify(
                f.request(), f.configuration(), List.of(f.packageMount()), f.staging(), f.observation());
        assertDoesNotThrow(() -> attestation.requireSatisfies(f.request().policy()));
        assertEquals("abcdef0123456789", attestation.containerId());
        assertEquals("a".repeat(64), attestation.imageSha256());
        assertEquals(16L * 1024 * 1024, attestation.effectiveWritableBytes());
    }

    @Test
    void rejectsWrongImageAndUntrustedRuntimeModes() throws Exception {
        Fixture f = fixture();
        var verifier = new PodmanRuntimeEvidenceVerifier();
        var wrongImage = copy(f.observation(), "e".repeat(64), true, false, false, "none",
                true, true, true, f.observation().mounts());
        assertThrows(SecurityException.class, () -> verifier.verify(
                f.request(), f.configuration(), List.of(f.packageMount()), f.staging(), wrongImage));
        var rootful = copy(f.observation(), "a".repeat(64), false, false, false, "none",
                true, true, true, f.observation().mounts());
        assertThrows(SecurityException.class, () -> verifier.verify(
                f.request(), f.configuration(), List.of(f.packageMount()), f.staging(), rootful));
        var credentialLeak = copy(f.observation(), "a".repeat(64), true, false, true, "none",
                true, true, true, f.observation().mounts());
        assertThrows(SecurityException.class, () -> verifier.verify(
                f.request(), f.configuration(), List.of(f.packageMount()), f.staging(), credentialLeak));
    }

    @Test
    void rejectsWeakerLimitsAndWritablePackageMount() throws Exception {
        Fixture f = fixture();
        var verifier = new PodmanRuntimeEvidenceVerifier();
        var excessive = new PodmanRuntimeEvidenceVerifier.RuntimeObservation(
                f.observation().containerId(), f.observation().imageSha256(), true, true,
                false, false, false, "none", true, true, true,
                f.observation().seccompProfileSha256(), 9_000, 600L * 1024 * 1024,
                12, 100, 16L * 1024 * 1024, f.observation().mounts());
        assertThrows(SecurityException.class, () -> verifier.verify(
                f.request(), f.configuration(), List.of(f.packageMount()), f.staging(), excessive));
        var writablePackage = new PodmanRuntimeEvidenceVerifier.RuntimeObservation(
                f.observation().containerId(), f.observation().imageSha256(), true, true,
                false, false, false, "none", true, true, true,
                f.observation().seccompProfileSha256(), 9_000, 256L * 1024 * 1024,
                12, 100, 16L * 1024 * 1024,
                List.of(
                        new PodmanRuntimeEvidenceVerifier.MountObservation(
                                f.packageMount().hostPath(), "/opt/wayang/worker/packages/0", false),
                        f.observation().mounts().get(1)));
        assertThrows(SecurityException.class, () -> verifier.verify(
                f.request(), f.configuration(), List.of(f.packageMount()), f.staging(), writablePackage));
    }

    @Test
    void rejectsExtraUnexpectedWritableMountAndSeccompMismatch() throws Exception {
        Fixture f = fixture();
        var verifier = new PodmanRuntimeEvidenceVerifier();
        var extraMount = new PodmanRuntimeEvidenceVerifier.RuntimeObservation(
                f.observation().containerId(), f.observation().imageSha256(), true, true,
                false, false, false, "none", true, true, true,
                f.observation().seccompProfileSha256(), 9_000, 256L * 1024 * 1024,
                12, 100, 16L * 1024 * 1024,
                List.of(f.observation().mounts().get(0), f.observation().mounts().get(1),
                        new PodmanRuntimeEvidenceVerifier.MountObservation(
                                f.staging().hostPath(), "/tmp/extra", false)));
        assertThrows(SecurityException.class, () -> verifier.verify(
                f.request(), f.configuration(), List.of(f.packageMount()), f.staging(), extraMount));
        var badSeccomp = new PodmanRuntimeEvidenceVerifier.RuntimeObservation(
                f.observation().containerId(), f.observation().imageSha256(), true, true,
                false, false, false, "none", true, true, true, "f".repeat(64),
                9_000, 256L * 1024 * 1024, 12, 100, 16L * 1024 * 1024,
                f.observation().mounts());
        assertThrows(SecurityException.class, () -> verifier.verify(
                f.request(), f.configuration(), List.of(f.packageMount()), f.staging(), badSeccomp));
    }

    private static PodmanRuntimeEvidenceVerifier.RuntimeObservation copy(
            PodmanRuntimeEvidenceVerifier.RuntimeObservation source, String image,
            boolean rootless, boolean privileged, boolean credentials, String network,
            boolean readOnly, boolean noNewPrivileges, boolean capabilitiesDropped,
            List<PodmanRuntimeEvidenceVerifier.MountObservation> mounts) {
        return new PodmanRuntimeEvidenceVerifier.RuntimeObservation(
                source.containerId(), image, source.running(), rootless, privileged,
                source.hostNamespaces(), credentials, network, readOnly, noNewPrivileges,
                capabilitiesDropped, source.seccompProfileSha256(), source.cpuMillis(),
                source.memoryBytes(), source.processLimit(), source.openFileLimit(),
                source.writableBytes(), mounts);
    }

    private static String sha256(byte[] bytes) throws Exception {
        return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
