package tech.kayys.wayang.generator.host.staging;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tech.kayys.wayang.generator.spi.OutputReceipt;
import tech.kayys.wayang.generator.spi.PlannedOutput;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GenerationStagingWorkspaceTest {
    @TempDir
    Path temporary;

    private static PlannedOutput output(String path) {
        return new PlannedOutput(path, "source.java", PlannedOutput.Ownership.GENERATED,
                PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED);
    }

    private static GenerationStagingWorkspace.Limits limits(long file, long total, int count) {
        return new GenerationStagingWorkspace.Limits(file, total, count, 8, 180);
    }

    @Test
    void writesOnlyPlannedOutputAndReturnsHostComputedReceipt() throws Exception {
        byte[] bytes = "class Example {}".getBytes(StandardCharsets.UTF_8);
        try (var workspace = new GenerationStagingWorkspace(temporary, List.of(output("src/Example.java")),
                limits(1024, 2048, 4))) {
            OutputReceipt receipt = workspace.write(output("src/Example.java"), new ByteArrayInputStream(bytes));
            String expected = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            assertEquals(expected, receipt.sha256());
            assertEquals(bytes.length, receipt.sizeBytes());
            assertEquals(1, workspace.writtenFileCount());
            assertEquals(bytes.length, workspace.writtenBytes());
            assertArrayEquals(bytes, Files.readAllBytes(workspace.rootForHostInspection().resolve("src/Example.java")));
            assertThrows(IOException.class,
                    () -> workspace.write(output("src/Other.java"), new ByteArrayInputStream(bytes)));
        }
    }

    @Test
    void rejectsCaseInsensitivePlanCollisions() {
        assertThrows(IOException.class, () -> new GenerationStagingWorkspace(temporary,
                List.of(output("src/A.java"), output("src/a.java")), limits(1024, 2048, 4)));
    }

    @Test
    void rejectsDuplicateWritesAndOversizedFiles() throws Exception {
        try (var workspace = new GenerationStagingWorkspace(temporary, List.of(output("A.java")),
                limits(3, 8, 2))) {
            assertThrows(IOException.class, () -> workspace.write(output("A.java"),
                    new ByteArrayInputStream("four".getBytes(StandardCharsets.UTF_8))));
            assertEquals(0, workspace.writtenFileCount());
            workspace.write(output("A.java"), new ByteArrayInputStream(new byte[]{1, 2, 3}));
            assertThrows(IOException.class, () -> workspace.write(output("A.java"),
                    new ByteArrayInputStream(new byte[]{1})));
        }
    }

    @Test
    void enforcesAggregateByteAndFileCountLimits() throws Exception {
        try (var workspace = new GenerationStagingWorkspace(temporary,
                List.of(output("A.java"), output("B.java")), limits(4, 3, 2))) {
            workspace.write(output("A.java"), new ByteArrayInputStream(new byte[]{1, 2}));
            assertThrows(IOException.class, () -> workspace.write(output("B.java"),
                    new ByteArrayInputStream(new byte[]{3, 4})));
            assertEquals(1, workspace.writtenFileCount());
            assertEquals(2, workspace.writtenBytes());
        }
    }

    @Test
    void closeRemovesWorkspaceAndDisablesFurtherWrites() throws Exception {
        var workspace = new GenerationStagingWorkspace(temporary, List.of(output("A.java")),
                limits(32, 32, 1));
        Path root = workspace.rootForHostInspection();
        workspace.close();
        assertFalse(Files.exists(root));
        assertThrows(IOException.class, () -> workspace.write(output("A.java"),
                new ByteArrayInputStream(new byte[]{1})));
    }

    @Test
    void rejectsSymlinkedParent() throws Exception {
        Path real = Files.createDirectory(temporary.resolve("real"));
        Path link = temporary.resolve("link");
        try {
            Files.createSymbolicLink(link, real);
        } catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
            return;
        }
        assertThrows(IOException.class, () -> new GenerationStagingWorkspace(link,
                List.of(output("A.java")), limits(32, 32, 1)));
    }
}
