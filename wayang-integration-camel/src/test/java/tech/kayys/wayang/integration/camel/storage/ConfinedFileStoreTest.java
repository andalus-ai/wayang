package tech.kayys.wayang.integration.camel.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tech.kayys.wayang.integration.ir.FileEndpointConfiguration;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ConfinedFileStoreTest {
    @TempDir Path storageRoot;

    @Test
    void writesListsAndReadsFilesWithinTheAuthorizedRoot() throws Exception {
        ConfinedFileStore store = store();
        var write = config(FileEndpointConfiguration.Operation.WRITE, "*.csv", 1024);
        assertEquals(8, store.write("tenant-a", write, "orders.csv",
                new ByteArrayInputStream("a,b\n1,2\n".getBytes())));
        var read = config(FileEndpointConfiguration.Operation.READ, "*.csv", 1024);
        assertEquals(List.of("orders.csv"), store.list("tenant-a", read));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertEquals(8, store.read("tenant-a", read, "orders.csv", output));
        assertEquals("a,b\n1,2\n", output.toString());
    }

    @Test
    void refusesExistingTargetsAndPayloadsOverTheConfiguredLimit() throws Exception {
        ConfinedFileStore store = store();
        var write = config(FileEndpointConfiguration.Operation.WRITE, "*.txt", 4);
        store.write("tenant-a", write, "existing.txt", new ByteArrayInputStream("ok".getBytes()));
        assertThrows(IOException.class, () -> store.write("tenant-a", write, "existing.txt",
                new ByteArrayInputStream("again".getBytes())));
        assertThrows(IOException.class, () -> store.write("tenant-a", write, "large.txt",
                new ByteArrayInputStream("12345".getBytes())));
        assertFalse(Files.exists(storageRoot.resolve("large.txt")));
        try (var files = Files.list(storageRoot)) {
            assertFalse(files.anyMatch(path -> path.getFileName().toString().endsWith(".part")));
        }
    }

    @Test
    void rejectsPathTraversalAndSymlinkEntries() throws Exception {
        Files.createDirectories(storageRoot.resolve("inbound"));
        Files.writeString(storageRoot.resolve("outside.csv"), "secret");
        Files.createSymbolicLink(storageRoot.resolve("inbound/escape.csv"), storageRoot.resolve("outside.csv"));
        ConfinedFileStore store = store();
        var read = new FileEndpointConfiguration("storage-main", "inbound",
                FileEndpointConfiguration.Operation.READ, "*.csv", 1024, 10, false);
        assertTrue(store.list("tenant-a", read).isEmpty());
        assertThrows(IOException.class, () -> store.read("tenant-a", read, "../outside.csv",
                new ByteArrayOutputStream()));
        assertThrows(IllegalArgumentException.class, () -> new FileEndpointConfiguration(
                "storage-main", "../outside", FileEndpointConfiguration.Operation.READ, "*.csv", 1024, 10, false));
        Path outside = Files.createTempDirectory("wayang-outside");
        Files.writeString(outside.resolve("leak.csv"), "must-not-be-visible");
        Files.createSymbolicLink(storageRoot.resolve("linked-directory"), outside);
        var linked = new FileEndpointConfiguration("storage-main", "linked-directory",
                FileEndpointConfiguration.Operation.READ, "*.csv", 1024, 10, false);
        assertThrows(IOException.class, () -> store.list("tenant-a", linked));
    }

    @Test
    void rejectsMoveAfterReadUntilAnArchivePolicyExists() throws Exception {
        var read = new FileEndpointConfiguration("storage-main", "",
                FileEndpointConfiguration.Operation.READ, "*.csv", 1024, 10, true);
        assertThrows(IOException.class, () -> store().list("tenant-a", read));
    }

    private ConfinedFileStore store() {
        return new ConfinedFileStore((tenantId, policyId) -> {
            assertEquals("tenant-a", tenantId);
            assertEquals("storage-main", policyId);
            return new FileStoragePolicyResolver.ResolvedFileStoragePolicy() {
                @Override public java.nio.file.SecureDirectoryStream<Path> openRoot() throws IOException {
                    return FileStoragePolicyResolver.ResolvedFileStoragePolicy.requireSecure(
                            Files.newDirectoryStream(storageRoot));
                }
                @Override public java.nio.file.FileSystem fileSystem() { return storageRoot.getFileSystem(); }
                @Override public long maxFileBytes() { return 1024; }
                @Override public int maxMessagesPerPoll() { return 25; }
                @Override public boolean readAllowed() { return true; }
                @Override public boolean writeAllowed() { return true; }
            };
        });
    }

    private static FileEndpointConfiguration config(FileEndpointConfiguration.Operation operation,
                                                     String pattern, long maxBytes) {
        return new FileEndpointConfiguration("storage-main", "",
                operation, pattern, maxBytes, 25, false);
    }
}
