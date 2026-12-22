package tech.kayys.wayang.generator.host.sandbox;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Reads cgroup-v2 controls through directory handles and no-follow relative opens.
 *
 * <p>The implementation requires a filesystem provider that supplies
 * {@link SecureDirectoryStream}; it fails closed rather than falling back to
 * path-based reads. Directory traversal starts at the filesystem root and
 * opens each component relative to an already-open directory handle. Control
 * files are opened relative to the verified cgroup directory with
 * {@link LinkOption#NOFOLLOW_LINKS} and are read under a strict byte bound.</p>
 *
 * <p>This prevents symlink traversal during component-by-component directory
 * opening and avoids reopening a resolved absolute path. It does not prove
 * that the mount is the mount identified by procfs mount ID, that procfs input
 * is authentic, or that the target PID belongs to a Podman container. It also
 * cannot make cgroupfs reads atomic with respect to privileged host
 * reconfiguration. Callers must establish those independent trust bindings.</p>
 */
public final class SecureCgroupV2Reader {
    private static final int MAX_CONTROL_BYTES = 4_096;
    private static final Set<String> CONTROL_FILES = Set.of("cpu.max", "memory.max", "pids.max");
    private static final Set<java.nio.file.OpenOption> READ_NOFOLLOW =
            Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);

    /** Raw, bounded values. They remain untrusted until tied to a trusted procfs/container identity. */
    public record ControlValues(String cpuMax, String memoryMax, String pidsMax) {
        public ControlValues {
            requireValue(cpuMax, "cpu.max");
            requireValue(memoryMax, "memory.max");
            requireValue(pidsMax, "pids.max");
        }
    }

    /**
     * Reads cpu.max, memory.max and pids.max beneath the exact lexical resolution.
     *
     * @throws IllegalStateException when secure relative directory operations
     *         are unavailable or the filesystem layout cannot be verified
     * @throws IllegalArgumentException when the resolution or a control file is unsafe
     */
    public ControlValues read(CgroupV2PathResolver.Resolution resolution) throws IOException {
        Objects.requireNonNull(resolution, "resolution");
        Path mountPoint = resolution.mountPoint();
        Path resolved = resolution.resolvedCgroupPath();
        if (!mountPoint.isAbsolute() || !resolved.isAbsolute() || !resolved.startsWith(mountPoint)) {
            throw new IllegalArgumentException("Cgroup resolution is outside its declared mount point");
        }

        Path relativeCgroup = mountPoint.relativize(resolved);
        try (SecureDirectoryStream<Path> root = openSecureRoot()) {
            List<SecureDirectoryStream<Path>> opened = new ArrayList<>();
            try {
                SecureDirectoryStream<Path> current = root;
                current = descend(current, mountPoint, opened);
                current = descend(current, relativeCgroup, opened);
                verifyDirectory(current, Path.of("."));
                String cpu = readControl(current, "cpu.max");
                String memory = readControl(current, "memory.max");
                String pids = readControl(current, "pids.max");
                return new ControlValues(cpu, memory, pids);
            } finally {
                closeReverse(opened);
            }
        }
    }

    private static SecureDirectoryStream<Path> openSecureRoot() throws IOException {
        DirectoryStream<Path> stream = Files.newDirectoryStream(Path.of("/"));
        if (!(stream instanceof SecureDirectoryStream<?> secure)) {
            stream.close();
            throw new IllegalStateException("Filesystem provider does not support secure directory streams");
        }
        @SuppressWarnings("unchecked")
        SecureDirectoryStream<Path> typed = (SecureDirectoryStream<Path>) secure;
        return typed;
    }

    private static SecureDirectoryStream<Path> descend(
            SecureDirectoryStream<Path> start,
            Path absoluteOrRelative,
            List<SecureDirectoryStream<Path>> opened) throws IOException {
        SecureDirectoryStream<Path> current = start;
        for (Path component : absoluteOrRelative) {
            String name = component.toString();
            if (name.isEmpty() || ".".equals(name) || "..".equals(name)
                    || name.indexOf('/') >= 0 || name.indexOf('\\\\') >= 0) {
                throw new IllegalArgumentException("Unsafe cgroup path component");
            }
            Path child = Path.of(name);
            verifyDirectory(current, child);
            SecureDirectoryStream<Path> next = current.newDirectoryStream(child, LinkOption.NOFOLLOW_LINKS);
            opened.add(next);
            current = next;
        }
        return current;
    }

    private static void verifyDirectory(SecureDirectoryStream<Path> parent, Path name) throws IOException {
        BasicFileAttributeView view = parent.getFileAttributeView(
                name, BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) {
            throw new IllegalStateException("Cannot inspect cgroup directory without following links");
        }
        BasicFileAttributes attributes = view.readAttributes();
        if (!attributes.isDirectory() || attributes.isSymbolicLink()) {
            throw new IllegalArgumentException("Cgroup path component is not a real directory");
        }
    }

    private static String readControl(SecureDirectoryStream<Path> directory, String file) throws IOException {
        if (!CONTROL_FILES.contains(file)) {
            throw new IllegalArgumentException("Unsupported cgroup control file");
        }
        BasicFileAttributeView view = directory.getFileAttributeView(
                Path.of(file), BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) {
            throw new IllegalStateException("Cannot inspect cgroup control file without following links");
        }
        BasicFileAttributes attributes = view.readAttributes();
        if (!attributes.isRegularFile() || attributes.isSymbolicLink()) {
            throw new IllegalArgumentException("Cgroup control is not a regular no-follow file");
        }

        try (SeekableByteChannel channel = directory.newByteChannel(Path.of(file), READ_NOFOLLOW)) {
            ByteBuffer buffer = ByteBuffer.allocate(MAX_CONTROL_BYTES + 1);
            while (buffer.hasRemaining()) {
                int count = channel.read(buffer);
                if (count < 0) break;
                if (count == 0) {
                    throw new IOException("Cgroup control read made no progress");
                }
            }
            if (buffer.position() > MAX_CONTROL_BYTES) {
                throw new IllegalArgumentException("Cgroup control exceeds the byte limit");
            }
            buffer.flip();
            byte[] bytes = new byte[buffer.remaining()];
            buffer.get(bytes);
            String value = new String(bytes, StandardCharsets.US_ASCII);
            if (value.isEmpty() || value.indexOf('\\u0000') >= 0) {
                throw new IllegalArgumentException("Cgroup control is empty or contains invalid bytes");
            }
            for (int i = 0; i < value.length(); i++) {
                if (value.charAt(i) > 0x7f) {
                    throw new IllegalArgumentException("Cgroup control is not ASCII");
                }
            }
            return value;
        }
    }

    private static void closeReverse(List<SecureDirectoryStream<Path>> opened) throws IOException {
        IOException failure = null;
        for (int i = opened.size() - 1; i >= 0; i--) {
            try {
                opened.get(i).close();
            } catch (IOException closeFailure) {
                if (failure == null) failure = closeFailure;
                else failure.addSuppressed(closeFailure);
            }
        }
        if (failure != null) throw failure;
    }

    private static void requireValue(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isEmpty() || value.length() > MAX_CONTROL_BYTES) {
            throw new IllegalArgumentException(field + " is empty or exceeds the byte limit");
        }
    }
}
