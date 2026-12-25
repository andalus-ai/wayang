package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileSystemReleaseArchiveInventoryTest {

    @TempDir
    Path temporary;

    @Test
    void inventoriesValidAndCorruptObjectsByHashingTheirBytes() throws Exception {
        Path root = temporary.resolve("archives");
        byte[] valid = "release bytes".getBytes(StandardCharsets.UTF_8);
        String validDigest = sha256(valid);
        writeObject(root, validDigest, valid);

        String corruptDigest = sha256("expected".getBytes(StandardCharsets.UTF_8));
        writeObject(root, corruptDigest, "different".getBytes(StandardCharsets.UTF_8));

        var report = scanner(root, 100, 1000, 10000).scan();
        assertTrue(report.complete());
        assertEquals(2, report.findings().size());
        assertTrue(report.findings().stream().anyMatch(f -> f.classification()
                == FileSystemReleaseArchiveInventory.Classification.VALID_OBJECT
                && validDigest.equals(f.expectedSha256())));
        assertTrue(report.findings().stream().anyMatch(f -> f.classification()
                == FileSystemReleaseArchiveInventory.Classification.CORRUPT_OBJECT
                && corruptDigest.equals(f.expectedSha256())));
        assertEquals(valid.length + "different".length(), report.bytesRead());
    }

    @Test
    void missingArchiveRootIsUnavailableNotACompleteEmptyInventory() {
        Path root = temporary.resolve("not-created");
        var report = scanner(root, 100, 1000, 10000).scan();

        assertFalse(report.complete());
        assertEquals(1, report.findings().size());
        assertEquals(FileSystemReleaseArchiveInventory.Classification.UNEXPECTED_ENTRY,
                report.findings().get(0).classification());
        assertTrue(report.findings().get(0).detail().contains("does not exist"));
    }

    @Test
    void reportsUnexpectedEntriesWithoutFollowingThem() throws Exception {
        Path root = temporary.resolve("archives");
        Files.createDirectories(root.resolve("notes"));
        Files.writeString(root.resolve("notes/readme.txt"), "not an archive");
        Path outside = temporary.resolve("outside.txt");
        Files.writeString(outside, "outside");
        try {
            Files.createSymbolicLink(root.resolve("linked.txt"), outside);
        } catch (UnsupportedOperationException | java.nio.file.FileSystemException unavailable) {
            // Symlink creation is not supported by every CI filesystem; the ordinary unexpected path is still tested.
        }

        var report = scanner(root, 100, 1000, 10000).scan();
        assertTrue(report.complete());
        assertTrue(report.findings().stream().anyMatch(f -> f.classification()
                == FileSystemReleaseArchiveInventory.Classification.UNEXPECTED_ENTRY));
        assertEquals("outside", Files.readString(outside));
    }

    @Test
    void marksEntryAndByteLimitExhaustionAsIncomplete() throws Exception {
        Path root = temporary.resolve("archives");
        byte[] one = "one".getBytes(StandardCharsets.UTF_8);
        byte[] two = "two".getBytes(StandardCharsets.UTF_8);
        writeObject(root, sha256(one), one);
        writeObject(root, sha256(two), two);

        var entryLimited = scanner(root, 1, 100, 1000).scan();
        assertFalse(entryLimited.complete());

        var byteLimited = scanner(root, 100, 100, 2).scan();
        assertFalse(byteLimited.complete());
        assertTrue(byteLimited.bytesRead() <= 2);
    }

    @Test
    void reportsOversizedObjectWithoutReadingItsContents() throws Exception {
        Path root = temporary.resolve("archives");
        byte[] bytes = "oversized".getBytes(StandardCharsets.UTF_8);
        String digest = sha256(bytes);
        writeObject(root, digest, bytes);

        var report = scanner(root, 100, 4, 100).scan();
        assertTrue(report.complete());
        assertEquals(0, report.bytesRead());
        assertEquals(FileSystemReleaseArchiveInventory.Classification.CORRUPT_OBJECT,
                report.findings().get(0).classification());
    }

    private static FileSystemReleaseArchiveInventory scanner(Path root, int entries, long perObject, long total) {
        return new FileSystemReleaseArchiveInventory(root,
                new FileSystemReleaseArchiveInventory.Limits(entries, perObject, total));
    }

    private static void writeObject(Path root, String digest, byte[] bytes) throws Exception {
        Path object = root.resolve(digest.substring(0, 2)).resolve(digest.substring(2, 4))
                .resolve(digest + ".zip");
        Files.createDirectories(object.getParent());
        Files.write(object, bytes);
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
