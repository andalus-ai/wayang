package tech.kayys.wayang.generator.host.sandbox;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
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
 * library must be built from the reviewed Linux source for the current
 * architecture and libc environment.</p>
 */
final class CgroupInspectionSession implements AutoCloseable {
    private static final int MAX_CONTROL_BYTES = 4_096;
    private static final int NATIVE_BUFFER_BYTES = MAX_CONTROL_BYTES + 1;
    private static final Set<String> ALLOWED_CONTROLS =
            Set.of("cpu.max", "memory.max", "pids.max");

    private static final Map<Path, NativeBindings> NATIVE_BINDINGS = new HashMap<>();

    private final NativeBindings bindings;
    private final ReentrantReadWriteLock lifecycle = new ReentrantReadWriteLock();
    private MemorySegment nativeSession;

    private CgroupInspectionSession(NativeBindings bindings, MemorySegment nativeSession) {
        this.bindings = bindings;
        this.nativeSession = nativeSession;
    }

    static CgroupInspectionSession open(
            Path nativeLibrary,
            Path absoluteCgroupDirectory,
            long expectedMountId) throws IOException {
        if (!System.getProperty("os.name", "").toLowerCase().contains("linux")) {
            throw new IOException("The FFM cgroup inspection prototype is Linux-only");
        }
        if (nativeLibrary == null || !Files.isRegularFile(nativeLibrary)) {
            throw new IOException("The FFM cgroup native library does not exist");
        }
        validateAbsolutePath(absoluteCgroupDirectory);
        if (expectedMountId <= 0) {
            throw new IllegalArgumentException("expectedMountId must be positive");
        }

        NativeBindings bindings = NativeBindings.load(nativeLibrary.toAbsolutePath().normalize());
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
        private final MethodHandle open;
        private final MethodHandle readControl;
        private final MethodHandle close;

        private NativeBindings(MethodHandle open, MethodHandle readControl, MethodHandle close) {
            this.open = open;
            this.readControl = readControl;
            this.close = close;
        }

        static synchronized NativeBindings load(Path library) throws IOException {
            Path canonicalLibrary = library.toAbsolutePath().normalize().toRealPath();
            NativeBindings existing = NATIVE_BINDINGS.get(canonicalLibrary);
            if (existing != null) {
                return existing;
            }
            NativeBindings loaded = loadUncached(canonicalLibrary);
            NATIVE_BINDINGS.put(canonicalLibrary, loaded);
            return loaded;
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
