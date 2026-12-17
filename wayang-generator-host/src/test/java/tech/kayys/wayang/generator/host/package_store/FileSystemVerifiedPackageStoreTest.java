package tech.kayys.wayang.generator.host.package_store;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tech.kayys.wayang.generator.planner.verification.PackageCoordinate;
import tech.kayys.wayang.generator.planner.verification.PackageKind;
import tech.kayys.wayang.generator.planner.verification.VerificationReceipt;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

class FileSystemVerifiedPackageStoreTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void storesAndOpensDigestCheckedPrivateSnapshot() throws Exception {
        byte[] bytes = "verified provider package".getBytes(StandardCharsets.UTF_8);
        VerificationReceipt receipt = receipt(bytes);
        FileSystemVerifiedPackageStore store = new FileSystemVerifiedPackageStore(
                temporaryDirectory.resolve("packages"), 1024);

        store.store(receipt, new ByteArrayInputStream(bytes));

        try (VerifiedPackageSnapshot snapshot = store.openSnapshot(receipt);
             var input = snapshot.openStream()) {
            assertEquals(bytes.length, snapshot.sizeBytes());
            assertArrayEquals(bytes, input.readAllBytes());
            assertThrows(IOException.class, snapshot::openStream);
        }
    }

    @Test
    void rejectsContentWhoseDigestDoesNotMatchReceipt() throws Exception {
        byte[] expected = "expected".getBytes(StandardCharsets.UTF_8);
        byte[] actual = "tampered".getBytes(StandardCharsets.UTF_8);
        FileSystemVerifiedPackageStore store = new FileSystemVerifiedPackageStore(
                temporaryDirectory.resolve("packages"), 1024);

        assertThrows(PackageStoreException.class,
                () -> store.store(receipt(expected), new ByteArrayInputStream(actual)));
        assertThrows(PackageStoreException.class, () -> store.openSnapshot(receipt(expected)));
    }

    @Test
    void rejectsReceiptSizeMismatch() throws Exception {
        byte[] bytes = "size mismatch".getBytes(StandardCharsets.UTF_8);
        VerificationReceipt correct = receipt(bytes);
        VerificationReceipt wrongSize = new VerificationReceipt(
                correct.coordinate(), correct.verifiedDigest(), bytes.length + 1L,
                correct.verifierId(), correct.trustPolicyId());
        FileSystemVerifiedPackageStore store = new FileSystemVerifiedPackageStore(
                temporaryDirectory.resolve("packages"), 1024);

        assertThrows(PackageStoreException.class,
                () -> store.store(wrongSize, new ByteArrayInputStream(bytes)));
    }

    @Test
    void enforcesStreamingByteLimit() throws Exception {
        byte[] bytes = "larger than configured limit".getBytes(StandardCharsets.UTF_8);
        FileSystemVerifiedPackageStore store = new FileSystemVerifiedPackageStore(
                temporaryDirectory.resolve("packages"), 4);

        assertThrows(PackageStoreException.class,
                () -> store.store(receipt(bytes), new ByteArrayInputStream(bytes)));
    }

    @Test
    void rejectsSymbolicLinkAsStoreRootWhenSupported() throws Exception {
        Path real = Files.createDirectory(temporaryDirectory.resolve("real"));
        Path link = temporaryDirectory.resolve("link");
        try {
            Files.createSymbolicLink(link, real);
        } catch (UnsupportedOperationException | IOException | SecurityException unsupported) {
            return;
        }
        assertThrows(IOException.class, () -> new FileSystemVerifiedPackageStore(link, 1024));
    }

    private static VerificationReceipt receipt(byte[] bytes) throws Exception {
        String digest = "sha256:" + HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(bytes));
        PackageCoordinate coordinate = new PackageCoordinate(
                PackageKind.PROVIDER,
                "tech.kayys.example",
                "1.2.3",
                digest,
                "kayys",
                "attestation:fixture-1",
                "tech.kayys.registry");
        return new VerificationReceipt(coordinate, digest, bytes.length, "test-verifier", "test-policy");
    }
}
