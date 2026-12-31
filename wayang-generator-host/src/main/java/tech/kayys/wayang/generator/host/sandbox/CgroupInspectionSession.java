package tech.kayys.wayang.generator.host.sandbox;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.HexFormat;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Experimental JDK 25 FFM binding for descriptor-backed Linux cgroup inspection.
 *
 * <p>The native shim owns the directory descriptor and returns only an opaque
 * session pointer. This class deliberately exposes no raw descriptor, native
 * pointer, arbitrary path read, or generic syscall operation. It is a prototype
 * and is not wired into provider execution.</p>
 *
 * <p>Run with {@code --enable-native-access=ALL-UNNAMED}. The supplied native
 * library must match an externally trusted SHA-256 digest. The verified bytes
 * are staged in a private directory before loading to avoid a hash-then-load
 * path replacement race.</p>
 */
final class CgroupInspectionSession implements AutoCloseable {
    private static final int MAX_CONTROL_BYTES = 4_096;
    private static final int NATIVE_BUFFER_BYTES = MAX_CONTROL_BYTES + 1;
    private static final long MAX_NATIVE_LIBRARY_BYTES = 64L * 1024 * 1024;
    private static final Set<String> ALLOWED_CONTROLS =
            Set.of("cpu.max", "memory.max", "pids.max");

    private final NativeBindings bindings;
    private final ReentrantReadWriteLock lifecycle = new ReentrantReadWriteLock();
    private MemorySegment nativeSession;

    private CgroupInspectionSession(NativeBindings bindings, MemorySegment nativeSession) {
        this.bindings = bindings;
        this.nativeSession = nativeSession;
    }

    static CgroupInspectionSession open(
            Path nativeLibrary,
            String expectedSha256,
            Path absoluteCgroupDirectory,
            long expectedMountId) throws IOException {
        if (!System.getProperty("os.name", "").toLowerCase().contains("linux")) {
            throw new IOException("The FFM cgroup inspection prototype is Linux-only");
        }
        if (nativeLibrary == null) {
            throw new IOException("The FFM cgroup native library path is required");
        }
        validateSha256(expectedSha256);
        validateAbsolutePath(absoluteCgroupDirectory);
        if (expectedMountId <= 0) {
            throw new IllegalArgumentException("expectedMountId must be positive");
        }

        NativeBindings bindings = NativeBindings.load(nativeLibrary, expectedSha256);
        try (Arena callArena = Arena.ofConfined()) {
            MemorySegment path = callArena.allocateFrom(absoluteCgroupDirectory.toString());
            MemorySegment error = callArena.allocate(ValueLayout.JAVA_INT);
            MemorySegment session = bindings.open(path, expectedMountId, error);
            if (session.address() == 0L) {
                throw nativeFailure("open/verify cgroup directory", error.get(ValueLayout.JAVA_INT, 0));
            }
            return new CgroupInspectionSession(bindings, session);
        } catch (IOException failure) {
            throw failure;
        } catch (Throwable failure) {
            throw invocationFailure("open/verify cgroup directory", failure);
        }
    }

    String readControl(String name) throws IOException {
        if (!ALLOWED_CONTROLS.contains(name)) {
            throw new IllegalArgumentException("Unsupported cgroup control file");
        }

        Lock readLock = lifecycle.readLock();
        readLock.lock();
        try {
            if (nativeSession.address() == 0L) {
                throw new IOException("Cgroup inspection session is closed");
            }
            try (Arena callArena = Arena.ofConfined()) {
                MemorySegment nativeName = callArena.allocateFrom(name);
                MemorySegment buffer = callArena.allocate(NATIVE_BUFFER_BYTES, 1);
                MemorySegment bytesRead = callArena.allocate(ValueLayout.JAVA_LONG);
                MemorySegment error = callArena.allocate(ValueLayout.JAVA_INT);
                int result = bindings.readControl(
                        nativeSession, nativeName, buffer, NATIVE_BUFFER_BYTES, bytesRead, error);
                if (result != 0) {
                    throw nativeFailure("read cgroup control " + name, error.get(ValueLayout.JAVA_INT, 0));
                }

                long length = bytesRead.get(ValueLayout.JAVA_LONG, 0);
                if (length <= 0 || length > MAX_CONTROL_BYTES) {
                    throw new IOException("Cgroup control is empty or exceeds the byte limit");
                }
                byte[] content = buffer.asSlice(0, length).toArray(ValueLayout.JAVA_BYTE);
                for (byte value : content) {
                    if (value == 0 || (value & 0x80) != 0) {
                        throw new IOException("Cgroup control contains non-ASCII or NUL bytes");
                    }
                }
                return new String(content, StandardCharsets.US_ASCII);
            } catch (IOException failure) {
                throw failure;
            } catch (Throwable failure) {
                throw invocationFailure("read cgroup control " + name, failure);
            }
        } finally {
            readLock.unlock();
        }
    }

    @Override
    public void close() throws IOException {
        Lock writeLock = lifecycle.writeLock();
        writeLock.lock();
        try {
            if (nativeSession.address() == 0L) {
                return;
            }
            MemorySegment closingSession = nativeSession;
            nativeSession = MemorySegment.NULL;
            try (Arena callArena = Arena.ofConfined()) {
                MemorySegment error = callArena.allocate(ValueLayout.JAVA_INT);
                int result = bindings.close(closingSession, error);
                if (result != 0) {
                    throw nativeFailure("close cgroup inspection session", error.get(ValueLayout.JAVA_INT, 0));
                }
            } catch (IOException failure) {
                throw failure;
            } catch (Throwable failure) {
                throw invocationFailure("close cgroup inspection session", failure);
            }
        } finally {
            writeLock.unlock();
        }
    }

    private static void validateSha256(String digest) {
        if (digest == null || !digest.matches("(?i)[0-9a-f]{64}")) {
            throw new IllegalArgumentException("A 64-character SHA-256 digest is required");
        }
    }

    private static void validateAbsolutePath(Path path) {
        if (path == null || !path.isAbsolute() || path.getNameCount() == 0) {
            throw new IllegalArgumentException("Cgroup directory must be a non-root absolute path");
        }
        for (Path component : path) {
            String value = component.toString();
            if (value.isEmpty() || ".".equals(value) || "..".equals(value)) {
                throw new IllegalArgumentException("Cgroup directory contains an unsafe path component");
            }
        }
    }

    private static IOException nativeFailure(String operation, int errno) {
        String reason = switch (errno) {
            case 2 -> "path or control file does not exist";
            case 18 -> "opened directory mount ID does not match the expected mount";
            case 22 -> "kernel rejected the syscall arguments or resolution flags";
            case 24, 23 -> "file descriptor limit was reached";
            case 38 -> "required Linux syscall is unavailable";
            case 40 -> "symlink or magic-link traversal was rejected";
            case 95 -> "kernel or filesystem does not support the required mount-ID operation";
            default -> "native operation failed";
        };
        return new IOException(operation + ": " + reason + " (errno " + errno + ")");
    }

    private static IOException invocationFailure(String operation, Throwable failure) {
        if (failure instanceof RuntimeException runtimeException) {
            throw runtimeException;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        return new IOException(operation + " failed at the FFM boundary", failure);
    }

    private static final class NativeBindings {
        private static final Map<String, NativeBindings> NATIVE_BINDINGS = new HashMap<>();

        private final MethodHandle open;
        private final MethodHandle readControl;
        private final MethodHandle close;

        private NativeBindings(MethodHandle open, MethodHandle readControl, MethodHandle close) {
            this.open = open;
            this.readControl = readControl;
            this.close = close;
        }

        static synchronized NativeBindings load(Path library, String expectedSha256) throws IOException {
            String expectedDigest = expectedSha256.toLowerCase();
            // Verify every supplied library before consulting the digest-keyed cache.
            // A cache hit must not bypass path, file-type, permission, size, or byte validation.
            Path source = library.toAbsolutePath().normalize();
            Path stagedLibrary = stageVerifiedLibrary(source, expectedDigest);
            Throwable primaryFailure = null;
            try {
                NativeBindings existing = NATIVE_BINDINGS.get(expectedDigest);
                if (existing != null) {
                    return existing;
                }

                NativeBindings loaded = loadUncached(stagedLibrary);
                NATIVE_BINDINGS.put(expectedDigest, loaded);
                return loaded;
            } catch (IOException | RuntimeException | Error failure) {
                primaryFailure = failure;
                throw failure;
            } finally {
                try {
                    Files.deleteIfExists(stagedLibrary);
                    Files.deleteIfExists(stagedLibrary.getParent());
                } catch (IOException cleanupFailure) {
                    if (primaryFailure != null) {
                        primaryFailure.addSuppressed(cleanupFailure);
                    } else {
                        throw cleanupFailure;
                    }
                }
            }
        }

        private static Path stageVerifiedLibrary(Path library, String expectedDigest) throws IOException {
            Path source = library.toAbsolutePath().normalize();
            PosixFileAttributes before = readTrustedSourceAttributes(source);
            if (before.size() <= 0 || before.size() > MAX_NATIVE_LIBRARY_BYTES) {
                throw new IOException("Native cgroup library size is outside the allowed range");
            }

            Path stagingDirectory = Files.createTempDirectory(
                    "wayang-cgroup-native-",
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
            Path stagedLibrary = stagingDirectory.resolve("libwayang_cgroup_ffm.so");
            boolean staged = false;
            try {
                MessageDigest digest = sha256();
                try (SeekableByteChannel channel = Files.newByteChannel(
                                source, Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS));
                        InputStream input = Channels.newInputStream(channel);
                        OutputStream output = Files.newOutputStream(
                                stagedLibrary,
                                StandardOpenOption.CREATE_NEW,
                                StandardOpenOption.WRITE)) {
                    byte[] buffer = new byte[16 * 1024];
                    long total = 0;
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        total += count;
                        if (total > MAX_NATIVE_LIBRARY_BYTES) {
                            throw new IOException("Native cgroup library exceeds the size limit");
                        }
                        digest.update(buffer, 0, count);
                        output.write(buffer, 0, count);
                    }
                }

                PosixFileAttributes after = readTrustedSourceAttributes(source);
                if (!sameFileSnapshot(before, after)) {
                    throw new IOException("Native cgroup library changed while it was being staged");
                }
                String actualDigest = HexFormat.of().formatHex(digest.digest());
                if (!MessageDigest.isEqual(
                        actualDigest.getBytes(StandardCharsets.US_ASCII),
                        expectedDigest.getBytes(StandardCharsets.US_ASCII))) {
                    throw new IOException("Native cgroup library SHA-256 digest does not match the trusted digest");
                }

                String stagedDigest = sha256Hex(stagedLibrary);
                if (!MessageDigest.isEqual(
                        stagedDigest.getBytes(StandardCharsets.US_ASCII),
                        expectedDigest.getBytes(StandardCharsets.US_ASCII))) {
                    throw new IOException("Staged native cgroup library failed SHA-256 verification");
                }

                Files.setPosixFilePermissions(stagedLibrary, PosixFilePermissions.fromString("r-x------"));
                staged = true;
                // Register the directory first: deleteOnExit processes entries in reverse order.
                stagingDirectory.toFile().deleteOnExit();
                stagedLibrary.toFile().deleteOnExit();
                return stagedLibrary;
            } finally {
                if (!staged) {
                    Files.deleteIfExists(stagedLibrary);
                    Files.deleteIfExists(stagingDirectory);
                }
            }
        }

        private static PosixFileAttributes readTrustedSourceAttributes(Path source) throws IOException {
            if (Files.isSymbolicLink(source)) {
                throw new IOException("Native cgroup library must not be a symbolic link");
            }
            PosixFileAttributeView view = Files.getFileAttributeView(
                    source, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (view == null) {
                throw new IOException("Native cgroup library requires POSIX file attributes");
            }
            PosixFileAttributes attributes = view.readAttributes();
            if (!attributes.isRegularFile()) {
                throw new IOException("Native cgroup library must be a regular file");
            }
            Set<PosixFilePermission> permissions = attributes.permissions();
            if (permissions.contains(PosixFilePermission.GROUP_WRITE)
                    || permissions.contains(PosixFilePermission.OTHERS_WRITE)) {
                throw new IOException("Native cgroup library must not be group- or world-writable");
            }
            return attributes;
        }

        private static boolean sameFileSnapshot(PosixFileAttributes before, PosixFileAttributes after) {
            return before.isRegularFile()
                    && after.isRegularFile()
                    && before.size() == after.size()
                    && before.lastModifiedTime().equals(after.lastModifiedTime())
                    && (before.fileKey() == null
                            ? after.fileKey() == null
                            : before.fileKey().equals(after.fileKey()));
        }

        private static MessageDigest sha256() throws IOException {
            try {
                return MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException impossible) {
                throw new IOException("SHA-256 is unavailable", impossible);
            }
        }

        private static String sha256Hex(Path path) throws IOException {
            MessageDigest digest = sha256();
            try (InputStream input = Files.newInputStream(path, StandardOpenOption.READ)) {
                byte[] buffer = new byte[16 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    digest.update(buffer, 0, count);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        }

        private static NativeBindings loadUncached(Path library) throws IOException {
            try {
                SymbolLookup symbols = SymbolLookup.libraryLookup(library, Arena.global());
                Linker linker = Linker.nativeLinker();
                MethodHandle open = linker.downcallHandle(
                        requiredSymbol(symbols, "wayang_cgroup_session_open"),
                        FunctionDescriptor.of(
                                ValueLayout.ADDRESS,
                                ValueLayout.ADDRESS,
                                ValueLayout.JAVA_LONG,
                                ValueLayout.ADDRESS));
                MethodHandle readControl = linker.downcallHandle(
                        requiredSymbol(symbols, "wayang_cgroup_session_read_control"),
                        FunctionDescriptor.of(
                                ValueLayout.JAVA_INT,
                                ValueLayout.ADDRESS,
                                ValueLayout.ADDRESS,
                                ValueLayout.ADDRESS,
                                ValueLayout.JAVA_LONG,
                                ValueLayout.ADDRESS,
                                ValueLayout.ADDRESS));
                MethodHandle close = linker.downcallHandle(
                        requiredSymbol(symbols, "wayang_cgroup_session_close"),
                        FunctionDescriptor.of(
                                ValueLayout.JAVA_INT,
                                ValueLayout.ADDRESS,
                                ValueLayout.ADDRESS));
                return new NativeBindings(open, readControl, close);
            } catch (RuntimeException failure) {
                throw new IOException("Unable to load the Linux cgroup FFM library", failure);
            } catch (Error failure) {
                throw failure;
            } catch (Throwable failure) {
                throw new IOException("Unable to load the Linux cgroup FFM library", failure);
            }
        }

        private static MemorySegment requiredSymbol(SymbolLookup symbols, String name) {
            return symbols.find(name).orElseThrow(() -> new IllegalArgumentException(
                    "Native cgroup library is missing symbol " + name));
        }

        MemorySegment open(MemorySegment path, long expectedMountId, MemorySegment error) throws Throwable {
            return (MemorySegment) open.invokeExact(path, expectedMountId, error);
        }

        int readControl(
                MemorySegment session,
                MemorySegment name,
                MemorySegment buffer,
                long capacity,
                MemorySegment bytesRead,
                MemorySegment error) throws Throwable {
            return (int) readControl.invokeExact(session, name, buffer, capacity, bytesRead, error);
        }

        int close(MemorySegment session, MemorySegment error) throws Throwable {
            return (int) close.invokeExact(session, error);
        }
    }
}
