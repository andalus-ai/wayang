package tech.kayys.wayang.agent;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Optional;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

class FileSystemAgentPackageArtifactStoreTest {

    @Test
    void storesAndRetrievesByContentDigest() throws Exception {
        FileSystemAgentPackageArtifactStore store = new FileSystemAgentPackageArtifactStore(
                Files.createTempDirectory("agent-artifacts"));
        byte[] bytes = "immutable package archive".getBytes(StandardCharsets.UTF_8);
        String digest = digest(bytes);

        var reference = store.putVerified("acme:triage", "1.2.3", digest, bytes);

        assertEquals("acme:triage", reference.packageId());
        assertEquals("1.2.3", reference.version());
        assertEquals(digest, reference.sha256());
        assertEquals(Optional.of(reference), store.find("acme:triage", "1.2.3"));
        assertEquals(digest, store.get(digest).orElseThrow().sha256());
        assertArrayEquals(bytes, store.get(digest).orElseThrow().archive());
    }

    @Test
    void duplicateUploadIsIdempotentAndCoordinateCannotBeRebound() throws Exception {
        FileSystemAgentPackageArtifactStore store = new FileSystemAgentPackageArtifactStore(
                Files.createTempDirectory("agent-artifacts"));
        byte[] first = "first".getBytes(StandardCharsets.UTF_8);
        String firstDigest = digest(first);
        var original = store.putVerified("acme:triage", "1.0.0", firstDigest, first);

        assertEquals(original, store.putVerified("acme:triage", "1.0.0", firstDigest, first));
        byte[] replacement = "replacement".getBytes(StandardCharsets.UTF_8);
        assertThrows(IllegalStateException.class,
                () -> store.putVerified("acme:triage", "1.0.0", digest(replacement), replacement));
    }

    @Test
    void rejectsMismatchedBytesAndUnsafeDigests() throws Exception {
        FileSystemAgentPackageArtifactStore store = new FileSystemAgentPackageArtifactStore(
                Files.createTempDirectory("agent-artifacts"));
        byte[] bytes = "package".getBytes(StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class,
                () -> store.putVerified("acme:triage", "1.0.0", "0".repeat(64), bytes));
        assertTrue(store.get("../../etc/passwd").isEmpty());
        assertTrue(store.find("../../etc/passwd", "1.0.0").isEmpty());
    }

    @Test
    void verifiesContentAgainWhenReadingAndDetectsCorruption() throws Exception {
        Path root = Files.createTempDirectory("agent-artifacts");
        FileSystemAgentPackageArtifactStore store = new FileSystemAgentPackageArtifactStore(root);
        byte[] bytes = "package".getBytes(StandardCharsets.UTF_8);
        String digest = digest(bytes);
        store.putVerified("acme:triage", "1.0.0", digest, bytes);
        Path object = root.resolve("objects").resolve(digest.substring(0, 2)).resolve(digest + ".zip");
        Files.writeString(object, "corrupt", StandardCharsets.UTF_8);

        assertThrows(IllegalStateException.class, () -> store.get(digest));
    }

    @Test
    void returnedArchiveBytesAreDefensiveCopies() throws Exception {
        FileSystemAgentPackageArtifactStore store = new FileSystemAgentPackageArtifactStore(
                Files.createTempDirectory("agent-artifacts"));
        byte[] bytes = "package".getBytes(StandardCharsets.UTF_8);
        String digest = digest(bytes);
        store.putVerified("acme:triage", "1.0.0", digest, bytes);
        var stored = store.get(digest).orElseThrow();
        byte[] exposed = stored.archive();
        exposed[0] = 0;
        assertArrayEquals(bytes, stored.archive());
    }


    @Test
    void deletesOnlyDigestVerifiedObjectsAndIsIdempotent() throws Exception {
        Path root = Files.createTempDirectory("agent-artifacts");
        FileSystemAgentPackageArtifactStore store = new FileSystemAgentPackageArtifactStore(root);
        byte[] bytes = "collectable package".getBytes(StandardCharsets.UTF_8);
        String digest = digest(bytes);
        store.putVerified("acme:collectable", "1.0.0", digest, bytes);
        var permit = ArtifactDeletionPermit.fromClaim(new AgentPackageArtifactCatalog.DigestClaim(
                digest, "gc-claim-token", Instant.now().plusSeconds(30), 1));

        assertEquals(CollectableAgentPackageArtifactStore.DeletionOutcome.DELETED, store.delete(permit));
        assertEquals(CollectableAgentPackageArtifactStore.DeletionOutcome.ALREADY_ABSENT, store.delete(permit));
        assertTrue(store.get(digest).isEmpty());
        // Coordinate metadata is not implicitly deleted by the byte-store capability.
        assertEquals(digest, store.find("acme:collectable", "1.0.0").orElseThrow().sha256());
    }

    @Test
    void refusesToDeleteCorruptObject() throws Exception {
        Path root = Files.createTempDirectory("agent-artifacts");
        FileSystemAgentPackageArtifactStore store = new FileSystemAgentPackageArtifactStore(root);
        byte[] bytes = "original package".getBytes(StandardCharsets.UTF_8);
        String digest = digest(bytes);
        store.putVerified("acme:corrupt", "1.0.0", digest, bytes);
        Path object = root.resolve("objects").resolve(digest.substring(0, 2)).resolve(digest + ".zip");
        Files.writeString(object, "tampered", StandardCharsets.UTF_8);
        var permit = ArtifactDeletionPermit.fromClaim(new AgentPackageArtifactCatalog.DigestClaim(
                digest, "gc-claim-token", Instant.now().plusSeconds(30), 1));

        assertThrows(IllegalStateException.class, () -> store.delete(permit));
        assertTrue(Files.exists(object));
    }

    @Test
    void refusesSymbolicLinkObjectWithoutTouchingItsTarget() throws Exception {
        Path root = Files.createTempDirectory("agent-artifacts");
        Path outside = Files.createTempFile("outside-agent-artifact", ".zip");
        Files.writeString(outside, "outside");
        FileSystemAgentPackageArtifactStore store = new FileSystemAgentPackageArtifactStore(root);
        byte[] bytes = "symlink target".getBytes(StandardCharsets.UTF_8);
        String digest = digest(bytes);
        Path object = root.resolve("objects").resolve(digest.substring(0, 2)).resolve(digest + ".zip");
        Files.createDirectories(object.getParent());
        Files.createSymbolicLink(object, outside);
        var permit = ArtifactDeletionPermit.fromClaim(new AgentPackageArtifactCatalog.DigestClaim(
                digest, "gc-claim-token", Instant.now().plusSeconds(30), 1));

        assertThrows(IllegalStateException.class, () -> store.delete(permit));
        assertTrue(Files.exists(outside));
        assertTrue(Files.isSymbolicLink(object));
    }

    @Test
    void ordinaryReadsStillSeeMissingBytesAfterDeletion() throws Exception {
        Path root = Files.createTempDirectory("agent-artifacts");
        FileSystemAgentPackageArtifactStore store = new FileSystemAgentPackageArtifactStore(root);
        byte[] bytes = "missing after delete".getBytes(StandardCharsets.UTF_8);
        String digest = digest(bytes);
        store.putVerified("acme:missing", "1.0.0", digest, bytes);
        var permit = ArtifactDeletionPermit.fromClaim(new AgentPackageArtifactCatalog.DigestClaim(
                digest, "gc-claim-token", Instant.now().plusSeconds(30), 1));
        store.delete(permit);

        assertFalse(store.get(digest).isPresent());
    }


    @Test
    void concurrentDeletesAcrossStoreInstancesSerializeOnDigestLock() throws Exception {
        Path root = Files.createTempDirectory("agent-artifacts");
        FileSystemAgentPackageArtifactStore first = new FileSystemAgentPackageArtifactStore(root);
        FileSystemAgentPackageArtifactStore second = new FileSystemAgentPackageArtifactStore(root);
        byte[] bytes = "concurrent deletion".getBytes(StandardCharsets.UTF_8);
        String digest = digest(bytes);
        first.putVerified("acme:concurrent-delete", "1.0.0", digest, bytes);
        var permit = ArtifactDeletionPermit.fromClaim(new AgentPackageArtifactCatalog.DigestClaim(
                digest, "concurrent-gc-token", Instant.now().plusSeconds(30), 1));
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<CollectableAgentPackageArtifactStore.DeletionOutcome> left = executor.submit(() -> {
                ready.countDown();
                start.await();
                return first.delete(permit);
            });
            Future<CollectableAgentPackageArtifactStore.DeletionOutcome> right = executor.submit(() -> {
                ready.countDown();
                start.await();
                return second.delete(permit);
            });
            ready.await();
            start.countDown();

            var leftOutcome = left.get();
            var rightOutcome = right.get();
            assertNotEquals(leftOutcome, rightOutcome);
            assertTrue(leftOutcome == CollectableAgentPackageArtifactStore.DeletionOutcome.DELETED
                    || leftOutcome == CollectableAgentPackageArtifactStore.DeletionOutcome.ALREADY_ABSENT);
            assertTrue(rightOutcome == CollectableAgentPackageArtifactStore.DeletionOutcome.DELETED
                    || rightOutcome == CollectableAgentPackageArtifactStore.DeletionOutcome.ALREADY_ABSENT);
        }

        assertTrue(first.get(digest).isEmpty());
    }

    private static String digest(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
