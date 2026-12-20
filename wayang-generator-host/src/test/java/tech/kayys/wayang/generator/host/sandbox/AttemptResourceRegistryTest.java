package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tech.kayys.wayang.generator.host.staging.GenerationStagingWorkspace;
import tech.kayys.wayang.generator.host.store.FileSystemVerifiedPackageStore;
import tech.kayys.wayang.generator.planner.verification.PackageCoordinate;
import tech.kayys.wayang.generator.planner.verification.PackageKind;
import tech.kayys.wayang.generator.planner.verification.VerificationReceipt;
import tech.kayys.wayang.generator.spi.PlannedOutput;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AttemptResourceRegistryTest {
    @TempDir
    Path temporary;

    @Test
    void bindsExactVerifiedPackagesAndStagingToOneOpaqueAttempt() throws Exception {
        byte[] bytes = "trusted-provider".getBytes(StandardCharsets.UTF_8);
        VerificationReceipt receipt = receipt(bytes);
        FileSystemVerifiedPackageStore store = store();
        store.store(receipt, new ByteArrayInputStream(bytes));
        var workspace = workspace();
        UUID attempt = UUID.randomUUID();

        Path stagingRoot = workspace.rootForHostInspection();
        try (var registry = new AttemptResourceRegistry(store)) {
            registry.register(attempt, List.of(receipt), workspace);
            try (var lease = registry.acquire(attempt, List.of(raw(receipt)))) {
                assertEquals(attempt, lease.attemptId());
                assertEquals(1, lease.packages().size());
                assertEquals(raw(receipt), lease.packages().getFirst().sha256());
                assertEquals(bytes.length, lease.packages().getFirst().sizeBytes());
                try (var packageStream = lease.packages().getFirst().openStream()) {
                    assertArrayEquals(bytes, packageStream.readAllBytes());
                }
                assertTrue(Files.isDirectory(lease.stagingDirectory()));
                assertThrows(IOException.class, () -> registry.closeAttempt(attempt));
                assertThrows(IOException.class, () -> registry.acquire(attempt, List.of(raw(receipt))));
            }
            registry.closeAttempt(attempt);
            assertEquals(0, registry.registeredAttemptCount());
            assertFalse(Files.exists(stagingRoot));
        }
    }

    @Test
    void rejectsWrongDigestSetAndDuplicateRegistration() throws Exception {
        byte[] bytes = "provider".getBytes(StandardCharsets.UTF_8);
        VerificationReceipt receipt = receipt(bytes);
        FileSystemVerifiedPackageStore store = store();
        store.store(receipt, new ByteArrayInputStream(bytes));
        var workspace = workspace();
        UUID attempt = UUID.randomUUID();

        try (var registry = new AttemptResourceRegistry(store)) {
            registry.register(attempt, List.of(receipt), workspace);
            assertThrows(IOException.class, () -> registry.acquire(attempt, List.of("0".repeat(64))));
            assertThrows(IOException.class, () -> registry.register(attempt, List.of(receipt), workspace));
            registry.closeAttempt(attempt);
        }
    }

    @Test
    void rejectsDuplicatePackageDigestsBeforeOpeningSnapshots() throws Exception {
        byte[] bytes = "provider".getBytes(StandardCharsets.UTF_8);
        VerificationReceipt receipt = receipt(bytes);
        var workspace = workspace();
        Path stagingRoot = workspace.rootForHostInspection();
        try (var registry = new AttemptResourceRegistry(store())) {
            assertThrows(IOException.class,
                    () -> registry.register(UUID.randomUUID(), List.of(receipt, receipt), workspace));
            assertFalse(Files.exists(stagingRoot));
        }
    }

    @Test
    void leaseCannotBeReleasedWhilePackageStreamIsStillOpen() throws Exception {
        byte[] bytes = "provider".getBytes(StandardCharsets.UTF_8);
        VerificationReceipt receipt = receipt(bytes);
        FileSystemVerifiedPackageStore store = store();
        store.store(receipt, new ByteArrayInputStream(bytes));
        UUID attempt = UUID.randomUUID();

        try (var registry = new AttemptResourceRegistry(store)) {
            registry.register(attempt, List.of(receipt), workspace());
            var lease = registry.acquire(attempt, List.of(raw(receipt)));
            var stream = lease.packages().getFirst().openStream();
            assertThrows(IOException.class, lease::close);
            assertThrows(IOException.class, () -> registry.closeAttempt(attempt));
            stream.close();
            lease.close();
            registry.closeAttempt(attempt);
        }
    }

    @Test
    void rejectsUnknownAndClosedAttempts() throws Exception {
        try (var registry = new AttemptResourceRegistry(store())) {
            assertThrows(IOException.class, () -> registry.acquire(UUID.randomUUID(), List.of("0".repeat(64))));
        }
    }

    @Test
    void leaseIsExclusiveAndHostPathsAreNotPartOfWorkerRequestContract() throws Exception {
        byte[] bytes = "provider".getBytes(StandardCharsets.UTF_8);
        VerificationReceipt receipt = receipt(bytes);
        FileSystemVerifiedPackageStore store = store();
        store.store(receipt, new ByteArrayInputStream(bytes));
        UUID attempt = UUID.randomUUID();

        try (var registry = new AttemptResourceRegistry(store)) {
            registry.register(attempt, List.of(receipt), workspace());
            var lease = registry.acquire(attempt, List.of(raw(receipt)));
            assertThrows(IOException.class, () -> registry.acquire(attempt, List.of(raw(receipt))));
            Path staging = lease.stagingDirectory();
            lease.close();
            assertThrows(IllegalStateException.class, lease::stagingDirectory);
            registry.closeAttempt(attempt);
            assertFalse(Files.exists(staging));
        }
    }

    private FileSystemVerifiedPackageStore store() throws IOException {
        return new FileSystemVerifiedPackageStore(temporary.resolve("packages"), 1024 * 1024);
    }

    private GenerationStagingWorkspace workspace() throws IOException {
        return new GenerationStagingWorkspace(temporary,
                List.of(new PlannedOutput("src/Generated.java", "source.java",
                        PlannedOutput.Ownership.GENERATED, PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED)),
                new GenerationStagingWorkspace.Limits(1024, 4096, 8, 8, 180));
    }

    private static VerificationReceipt receipt(byte[] bytes) throws Exception {
        String digest = "sha256:" + HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(bytes));
        PackageCoordinate coordinate = new PackageCoordinate(PackageKind.PROVIDER,
                "tech.kayys.example", "1.2.3", digest, "kayys", "attestation:fixture-1",
                "tech.kayys.registry");
        return new VerificationReceipt(coordinate, digest, bytes.length, "test-verifier", "test-policy");
    }

    private static String raw(VerificationReceipt receipt) {
        return receipt.verifiedDigest().substring("sha256:".length());
    }
}
