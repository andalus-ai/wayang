package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileSystemReleaseArchiveStoreTest {

    @TempDir
    Path temporary;

    @Test
    void storesContentAddressedArchivesIdempotentlyAndVerifiesReads() throws Exception {
        var store = new FileSystemReleaseArchiveStore(temporary.resolve("archives"), 1024 * 1024);
        byte[] bytes = "release archive bytes".getBytes(StandardCharsets.UTF_8);
        String digest = sha256(bytes);

        store.put(digest, bytes);
        store.put(digest, bytes);
        assertArrayEquals(bytes, store.get(digest).orElseThrow());
        assertTrue(store.get("0".repeat(64)).isEmpty());

        Path object = temporary.resolve("archives").resolve(digest.substring(0, 2))
                .resolve(digest.substring(2, 4)).resolve(digest + ".zip");
        Files.write(object, "tampered".getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalStateException.class, () -> store.get(digest),
                "a corrupted object must never be returned");
        assertThrows(IllegalStateException.class, () -> store.put(digest, bytes),
                "a corrupted content-addressed object must not be overwritten");
    }

    @Test
    void rejectsInvalidDigestsAndOversizedArchivesBeforeWriting() throws Exception {
        var store = new FileSystemReleaseArchiveStore(temporary.resolve("bounded"), 8);
        byte[] bytes = "too large".getBytes(StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> store.put("not-a-digest", bytes));
        assertThrows(IllegalArgumentException.class, () -> store.put(sha256(bytes), bytes));
        try (var files = Files.list(temporary.resolve("bounded"))) {
            assertTrue(files.findAny().isEmpty());
        }
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
