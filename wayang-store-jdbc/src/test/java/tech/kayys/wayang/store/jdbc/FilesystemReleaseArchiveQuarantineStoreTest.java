package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FilesystemReleaseArchiveQuarantineStoreTest {
    @TempDir Path temporary;

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    @Test
    void quarantinesWithoutReplacingAndIsSafeToRetry() throws Exception {
        Path root = temporary.toRealPath();
        Path active = Files.createDirectory(root.resolve("active"));
        Path quarantine = Files.createDirectory(root.resolve("quarantine"));
        byte[] bytes = "immutable archive".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String digest = sha256(bytes);
        Path source = active.resolve("objects").resolve("archive.zip");
        Files.createDirectories(source.getParent());
        Files.write(source, bytes);

        var store = new FilesystemReleaseArchiveQuarantineStore(active, quarantine);
        assertEquals(FilesystemReleaseArchiveQuarantineStore.Outcome.MOVED,
                store.quarantine(Path.of("objects/archive.zip"), digest));
        Path target = quarantine.resolve(digest.substring(0, 2)).resolve(digest);
        assertArrayEquals(bytes, Files.readAllBytes(target));
        assertFalse(Files.exists(source));
        assertEquals(FilesystemReleaseArchiveQuarantineStore.Outcome.ALREADY_QUARANTINED,
                store.quarantine(Path.of("objects/archive.zip"), digest));
    }

    @Test
    void refusesDigestMismatchAndTraversal() throws Exception {
        Path root = temporary.toRealPath();
        Path active = Files.createDirectory(root.resolve("active"));
        Path quarantine = Files.createDirectory(root.resolve("quarantine"));
        Path source = active.resolve("archive.zip");
        Files.writeString(source, "not the expected content");
        var store = new FilesystemReleaseArchiveQuarantineStore(active, quarantine);
        assertThrows(java.io.IOException.class,
                () -> store.quarantine(Path.of("archive.zip"), "a".repeat(64)));
        assertTrue(Files.exists(source));
        assertThrows(IllegalArgumentException.class,
                () -> store.quarantine(Path.of("../outside"), "a".repeat(64)));
    }

    @Test
    void refusesSymlinkedQuarantinePrefixWithoutRemovingActiveObject() throws Exception {
        Path root = temporary.toRealPath();
        Path active = Files.createDirectory(root.resolve("active"));
        Path quarantine = Files.createDirectory(root.resolve("quarantine"));
        Path outside = Files.createDirectory(temporary.resolve("outside"));
        byte[] bytes = "still active".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String digest = sha256(bytes);
        Path source = active.resolve("archive.zip");
        Files.write(source, bytes);
        try {
            Files.createSymbolicLink(quarantine.resolve(digest.substring(0, 2)), outside);
        } catch (UnsupportedOperationException | java.nio.file.FileSystemException unavailable) {
            return;
        }
        var store = new FilesystemReleaseArchiveQuarantineStore(active, quarantine);
        assertThrows(java.io.IOException.class,
                () -> store.quarantine(Path.of("archive.zip"), digest));
        assertArrayEquals(bytes, Files.readAllBytes(source));
        try (var entries = Files.list(outside)) { assertEquals(0, entries.count()); }
    }

    @Test
    void refusesSymlinksAndOverlappingRoots() throws Exception {
        Path root = temporary.toRealPath();
        Path active = Files.createDirectory(root.resolve("active"));
        Path quarantine = Files.createDirectory(root.resolve("quarantine"));
        Path outside = Files.writeString(temporary.resolve("outside.zip"), "outside");
        Files.createSymbolicLink(active.resolve("link.zip"), outside);
        var store = new FilesystemReleaseArchiveQuarantineStore(active, quarantine);
        assertThrows(java.io.IOException.class,
                () -> store.quarantine(Path.of("link.zip"), "a".repeat(64)));
        assertThrows(IllegalArgumentException.class,
                () -> new FilesystemReleaseArchiveQuarantineStore(active, active.resolve("nested")));
    }
}
