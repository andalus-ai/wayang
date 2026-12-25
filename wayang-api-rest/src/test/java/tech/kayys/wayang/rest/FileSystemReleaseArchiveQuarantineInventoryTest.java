package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileSystemReleaseArchiveQuarantineInventoryTest {
    @TempDir Path temporary;

    @Test
    void verifiesQuarantineLayoutAndContentDigest() throws Exception {
        Path root = temporary.resolve("quarantine");
        byte[] bytes = "quarantined release".getBytes(StandardCharsets.UTF_8);
        String digest = sha256(bytes);
        writeObject(root, digest, bytes);
        String corrupt = sha256("expected".getBytes(StandardCharsets.UTF_8));
        writeObject(root, corrupt, "corrupt".getBytes(StandardCharsets.UTF_8));

        var report = scanner(root, 100, 1000, 10000).scan();
        assertTrue(report.complete());
        assertTrue(report.findings().stream().anyMatch(f -> f.expectedSha256() != null
                && f.expectedSha256().equals(digest)
                && f.classification() == FileSystemReleaseArchiveQuarantineInventory.Classification.VALID_OBJECT));
        assertTrue(report.findings().stream().anyMatch(f -> f.expectedSha256() != null
                && f.expectedSha256().equals(corrupt)
                && f.classification() == FileSystemReleaseArchiveQuarantineInventory.Classification.CORRUPT_OBJECT));
    }

    @Test
    void missingRootAndUnexpectedEntriesAreNotTreatedAsCleanInventory() throws Exception {
        var missing = scanner(temporary.resolve("missing"), 100, 1000, 10000).scan();
        assertFalse(missing.complete());

        Path root = temporary.resolve("quarantine");
        Path unexpected = Files.createDirectories(root.resolve("not-a-prefix/nested"));
        Files.writeString(unexpected.resolve("object"), "unexpected");
        var report = scanner(root, 100, 1000, 10000).scan();
        // The scanner reports the unexpected directory but deliberately skips its subtree.
        assertFalse(report.complete());
        assertTrue(report.findings().stream().anyMatch(f -> f.classification()
                == FileSystemReleaseArchiveQuarantineInventory.Classification.UNEXPECTED_ENTRY));
    }

    @Test
    void reportsSymlinkedPrefixWithoutTraversingOutsideDirectory() throws Exception {
        Path root = temporary.resolve("quarantine");
        Files.createDirectories(root);
        Path outside = Files.createDirectory(temporary.resolve("outside"));
        String digest = "ab" + "c".repeat(62);
        Files.writeString(outside.resolve(digest), "outside bytes");
        try {
            Files.createSymbolicLink(root.resolve("ab"), outside);
        } catch (UnsupportedOperationException | java.nio.file.FileSystemException unavailable) {
            return;
        }

        var report = scanner(root, 100, 1000, 10000).scan();
        assertTrue(report.complete());
        assertTrue(report.findings().stream().anyMatch(f -> f.classification()
                == FileSystemReleaseArchiveQuarantineInventory.Classification.UNEXPECTED_ENTRY));
        assertFalse(report.findings().stream().anyMatch(f -> digest.equals(f.expectedSha256())));
        assertEquals("outside bytes", Files.readString(outside.resolve(digest)));
    }

    @Test
    void marksEntryAndByteLimitExhaustionIncomplete() throws Exception {
        Path root = temporary.resolve("quarantine");
        byte[] first = "first".getBytes(StandardCharsets.UTF_8);
        byte[] second = "second".getBytes(StandardCharsets.UTF_8);
        writeObject(root, sha256(first), first);
        writeObject(root, sha256(second), second);

        assertFalse(scanner(root, 1, 100, 1000).scan().complete());
        var byteLimited = scanner(root, 100, 100, 2).scan();
        assertFalse(byteLimited.complete());
        assertTrue(byteLimited.bytesRead() <= 2);
    }

    @Test
    void rejectsSymlinkRootWithoutFollowingIt() throws Exception {
        Path outside = temporary.resolve("outside");
        Files.createDirectories(outside);
        Path link = temporary.resolve("quarantine-link");
        try {
            Files.createSymbolicLink(link, outside);
        } catch (UnsupportedOperationException | java.nio.file.FileSystemException unavailable) {
            return;
        }
        var report = scanner(link, 100, 1000, 10000).scan();
        assertFalse(report.complete());
        assertTrue(report.findings().stream().anyMatch(f -> f.detail().contains("non-symbolic")));
    }

    private static FileSystemReleaseArchiveQuarantineInventory scanner(
            Path root, int entries, long perObject, long total) {
        return new FileSystemReleaseArchiveQuarantineInventory(root,
                new FileSystemReleaseArchiveQuarantineInventory.Limits(entries, perObject, total));
    }

    private static void writeObject(Path root, String digest, byte[] bytes) throws Exception {
        Path object = root.resolve(digest.substring(0, 2)).resolve(digest);
        Files.createDirectories(object.getParent());
        Files.write(object, bytes);
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
