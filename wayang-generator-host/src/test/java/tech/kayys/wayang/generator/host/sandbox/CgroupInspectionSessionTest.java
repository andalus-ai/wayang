package tech.kayys.wayang.generator.host.sandbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/** Linux integration tests for the experimental FFM-to-openat2/statx boundary. */
@EnabledOnOs(OS.LINUX)
class CgroupInspectionSessionTest {
    @TempDir
    static Path nativeBuildDirectory;

    @TempDir
    Path temporaryDirectory;

    private static Path nativeLibrary;

    @BeforeAll
    static void compileNativeShim() throws Exception {
        String configuredLibrary = System.getProperty("wayang.cgroup.native.library");
        if (configuredLibrary != null && !configuredLibrary.isBlank()) {
            nativeLibrary = Path.of(configuredLibrary).toAbsolutePath().normalize();
            assertTrue(Files.isRegularFile(nativeLibrary) && !Files.isSymbolicLink(nativeLibrary),
                    "Configured native FFM library must be a regular, non-symlink file");
            assertTrue(Files.isReadable(nativeLibrary), "Configured native FFM library is not readable");
            return;
        }

        Path source = Path.of("src/main/native/linux/wayang_cgroup_ffm.c").toAbsolutePath();
        nativeLibrary = nativeBuildDirectory.resolve("libwayang_cgroup_ffm.so");
        Process process = new ProcessBuilder(
                "cc",
                "-std=c11",
                "-O2",
                "-fPIC",
                "-shared",
                "-Wall",
                "-Wextra",
                "-o",
                nativeLibrary.toString(),
                source.toString())
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        assertEquals(0, exitCode, () -> "Native FFM shim compilation failed: " + output);
        assertTrue(Files.isRegularFile(nativeLibrary), "Native FFM shim was not created");
    }

    @Test
    void retainsTheVerifiedDirectoryDescriptorWhenTheOriginalPathIsReplaced() throws Exception {
        Path cgroup = Files.createDirectory(temporaryDirectory.resolve("cgroup"));
        writeControls(cgroup, "100000 100000\n", "536870912\n", "128\n");
        long mountId = mountIdFor(cgroup);

        try (CgroupInspectionSession session = CgroupInspectionSession.open(nativeLibrary, nativeLibrarySha256(), cgroup, mountId)) {
            Path moved = temporaryDirectory.resolve("original-cgroup");
            Files.move(cgroup, moved);
            Files.createDirectory(cgroup);
            writeControls(cgroup, "max 100000\n", "max\n", "max\n");

            assertEquals("100000 100000\n", session.readControl("cpu.max"));
            assertEquals("536870912\n", session.readControl("memory.max"));
            assertEquals("128\n", session.readControl("pids.max"));
        }
    }

    @Test
    void rejectsAMountIdThatDoesNotBelongToTheOpenedDirectory() throws Exception {
        Path cgroup = Files.createDirectory(temporaryDirectory.resolve("cgroup"));
        writeControls(cgroup, "100000 100000\n", "536870912\n", "128\n");

        IOException failure = assertThrows(
                IOException.class,
                () -> CgroupInspectionSession.open(nativeLibrary, nativeLibrarySha256(), cgroup, mountIdFor(cgroup) + 1));
        assertTrue(failure.getMessage().contains("mount ID"));
    }

    @Test
    void rejectsSymlinkTraversalBeforeReturningASession() throws Exception {
        Path cgroup = Files.createDirectory(temporaryDirectory.resolve("real-cgroup"));
        writeControls(cgroup, "100000 100000\n", "536870912\n", "128\n");
        Path link = temporaryDirectory.resolve("cgroup-link");
        Files.createSymbolicLink(link, cgroup);

        assertThrows(
                IOException.class,
                () -> CgroupInspectionSession.open(nativeLibrary, nativeLibrarySha256(), link, mountIdFor(cgroup)));
    }

    @Test
    void rejectsSymlinkedControlFiles() throws Exception {
        Path cgroup = Files.createDirectory(temporaryDirectory.resolve("cgroup"));
        Path outside = temporaryDirectory.resolve("outside-control");
        Files.writeString(outside, "untrusted\\n", StandardCharsets.US_ASCII);
        Files.createSymbolicLink(cgroup.resolve("cpu.max"), outside);
        Files.writeString(cgroup.resolve("memory.max"), "536870912\\n", StandardCharsets.US_ASCII);
        Files.writeString(cgroup.resolve("pids.max"), "128\\n", StandardCharsets.US_ASCII);

        try (CgroupInspectionSession session =
                     CgroupInspectionSession.open(nativeLibrary, nativeLibrarySha256(), cgroup, mountIdFor(cgroup))) {
            assertThrows(IOException.class, () -> session.readControl("cpu.max"));
        }
    }

    @Test
    void keepsTheControlFileAllowlistAndMakesCloseTerminalAndIdempotent() throws Exception {
        Path cgroup = Files.createDirectory(temporaryDirectory.resolve("cgroup"));
        writeControls(cgroup, "100000 100000\n", "536870912\n", "128\n");
        CgroupInspectionSession session =
                CgroupInspectionSession.open(nativeLibrary, nativeLibrarySha256(), cgroup, mountIdFor(cgroup));

        assertThrows(IllegalArgumentException.class, () -> session.readControl("../etc/passwd"));
        session.close();
        session.close();
        assertThrows(IOException.class, () -> session.readControl("cpu.max"));
    }

    @Test
    void rejectsEmptyAndOversizedControlValues() throws Exception {
        Path cgroup = Files.createDirectory(temporaryDirectory.resolve("cgroup"));
        Files.writeString(cgroup.resolve("cpu.max"), "x".repeat(4_097), StandardCharsets.US_ASCII);
        Files.writeString(cgroup.resolve("memory.max"), "", StandardCharsets.US_ASCII);
        Files.writeString(cgroup.resolve("pids.max"), "128\n", StandardCharsets.US_ASCII);

        try (CgroupInspectionSession session =
                     CgroupInspectionSession.open(nativeLibrary, nativeLibrarySha256(), cgroup, mountIdFor(cgroup))) {
            assertThrows(IOException.class, () -> session.readControl("cpu.max"));
            assertThrows(IOException.class, () -> session.readControl("memory.max"));
        }
    }

    @Test
    void serializesCloseAgainstConcurrentReadsAndRejectsReadsAfterClose() throws Exception {
        Path cgroup = Files.createDirectory(temporaryDirectory.resolve("cgroup"));
        writeControls(cgroup, "100000 100000\n", "536870912\n", "128\n");
        CgroupInspectionSession session =
                CgroupInspectionSession.open(nativeLibrary, nativeLibrarySha256(), cgroup, mountIdFor(cgroup));

        int workers = 6;
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch firstSuccessfulReads = new CountDownLatch(workers);
        ExecutorService executor = Executors.newFixedThreadPool(workers);
        List<Future<Integer>> reads = new ArrayList<>();
        try {
            for (int worker = 0; worker < workers; worker++) {
                reads.add(executor.submit(() -> {
                    ready.countDown();
                    assertTrue(start.await(5, TimeUnit.SECONDS));
                    int successfulReads = 0;
                    boolean observedClose = false;
                    while (!observedClose) {
                        try {
                            assertEquals("100000 100000\n", session.readControl("cpu.max"));
                            successfulReads++;
                            if (successfulReads == 1) {
                                firstSuccessfulReads.countDown();
                            }
                        } catch (IOException closed) {
                            assertTrue(closed.getMessage().contains("closed"));
                            observedClose = true;
                        }
                    }
                    assertTrue(observedClose, "Reader must observe the session closing");
                    return successfulReads;
                }));
            }

            assertTrue(ready.await(5, TimeUnit.SECONDS), "Reader threads did not become ready");
            start.countDown();
            assertTrue(firstSuccessfulReads.await(5, TimeUnit.SECONDS),
                    "Every reader must complete a native read before close begins");
            session.close();

            int totalSuccessfulReads = 0;
            for (Future<Integer> read : reads) {
                int successfulReads = read.get(10, TimeUnit.SECONDS);
                assertTrue(successfulReads >= 1, "Each reader must complete at least one read before close");
                totalSuccessfulReads += successfulReads;
            }
            assertTrue(totalSuccessfulReads >= workers);
            assertThrows(IOException.class, () -> session.readControl("cpu.max"));
        } finally {
            session.close();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void rejectsDifferentLibraryContentsEvenWhenTheExpectedDigestIsAlreadyCached() throws Exception {
        Path cgroup = Files.createDirectory(temporaryDirectory.resolve("cgroup"));
        writeControls(cgroup, "100000 100000\n", "536870912\n", "128\n");
        String trustedDigest = nativeLibrarySha256();

        // Prime the digest-keyed binding cache with the legitimate library.
        try (CgroupInspectionSession ignored =
                     CgroupInspectionSession.open(nativeLibrary, trustedDigest, cgroup, mountIdFor(cgroup))) {
            assertTrue(ignored != null);
        }

        // This is a regular, non-group/world-writable file, but it does not contain
        // the bytes represented by trustedDigest. A cache hit must not skip hashing.
        Path differentLibrary = temporaryDirectory.resolve("different-native-library.so");
        Files.writeString(differentLibrary, "not the trusted native library", StandardCharsets.US_ASCII);

        IOException failure = assertThrows(
                IOException.class,
                () -> CgroupInspectionSession.open(
                        differentLibrary, trustedDigest, cgroup, mountIdFor(cgroup)));
        assertTrue(failure.getMessage().contains("SHA-256"));
    }

    @Test
    void rejectsNativeLibraryWhenItsDigestDoesNotMatchTheTrustedValue() throws Exception {
        Path cgroup = Files.createDirectory(temporaryDirectory.resolve("cgroup"));
        writeControls(cgroup, "100000 100000\\n", "536870912\\n", "128\\n");

        IOException failure = assertThrows(
                IOException.class,
                () -> CgroupInspectionSession.open(
                        nativeLibrary, "0".repeat(64), cgroup, mountIdFor(cgroup)));
        assertTrue(failure.getMessage().contains("SHA-256"));
    }

    @Test
    void rejectsSymbolicLinkAsNativeLibrary() throws Exception {
        Path cgroup = Files.createDirectory(temporaryDirectory.resolve("cgroup"));
        writeControls(cgroup, "100000 100000\\n", "536870912\\n", "128\\n");
        Path libraryLink = temporaryDirectory.resolve("native-library-link.so");
        Files.createSymbolicLink(libraryLink, nativeLibrary);

        assertThrows(
                IOException.class,
                () -> CgroupInspectionSession.open(
                        libraryLink, nativeLibrarySha256(), cgroup, mountIdFor(cgroup)));
    }


    @Test
    void rejectsGroupWritableNativeLibrarySources() throws Exception {
        Path cgroup = Files.createDirectory(temporaryDirectory.resolve("cgroup"));
        writeControls(cgroup, "100000 100000\\n", "536870912\\n", "128\\n");
        Path writableLibrary = temporaryDirectory.resolve("group-writable.so");
        Files.copy(nativeLibrary, writableLibrary);
        var permissions = PosixFilePermissions.fromString("rwxr-xr-x");
        permissions.add(PosixFilePermission.GROUP_WRITE);
        Files.setPosixFilePermissions(writableLibrary, permissions);

        IOException failure = assertThrows(
                IOException.class,
                () -> CgroupInspectionSession.open(
                        writableLibrary, nativeLibrarySha256(), cgroup, mountIdFor(cgroup)));
        assertTrue(failure.getMessage().contains("group- or world-writable"));
    }

    private static String nativeLibrarySha256() throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(nativeLibrary)));
    }

    private static void writeControls(Path directory, String cpu, String memory, String pids) throws IOException {
        Files.writeString(directory.resolve("cpu.max"), cpu, StandardCharsets.US_ASCII);
        Files.writeString(directory.resolve("memory.max"), memory, StandardCharsets.US_ASCII);
        Files.writeString(directory.resolve("pids.max"), pids, StandardCharsets.US_ASCII);
    }

    private static long mountIdFor(Path directory) throws IOException {
        Path target = directory.toRealPath();
        return Files.readAllLines(Path.of("/proc/self/mountinfo"), StandardCharsets.UTF_8).stream()
                .map(CgroupInspectionSessionTest::mountEntry)
                .filter(entry -> target.startsWith(entry.mountPoint()))
                .max(Comparator.comparingInt(entry -> entry.mountPoint().getNameCount()))
                .orElseThrow(() -> new IOException("No mountinfo entry covers " + target))
                .mountId();
    }

    private static MountEntry mountEntry(String line) {
        String[] sections = line.split(" - ", 2);
        String[] fields = sections[0].split(" ");
        if (fields.length < 5) {
            throw new IllegalArgumentException("Malformed /proc/self/mountinfo line");
        }
        return new MountEntry(Long.parseLong(fields[0]), Path.of(unescapeMountField(fields[4])).normalize());
    }

    private static String unescapeMountField(String value) {
        return value.replace("\\040", " ")
                .replace("\\011", "\t")
                .replace("\\012", "\n")
                .replace("\\134", "\\");
    }

    private record MountEntry(long mountId, Path mountPoint) {
    }
}
