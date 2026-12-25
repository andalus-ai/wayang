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
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Acquires one process's cgroup and mountinfo metadata through a single secure
 * procfs directory handle, and resolves the metadata lexically. The result is
 * not proof that the mapped mount is the host mount used by the inspector.
 */
public final class ProcfsCgroupMetadataReader {
    private static final int MAX_CGROUP_BYTES = 1_048_576;
    private static final int MAX_MOUNTINFO_BYTES = 1_048_576;
    private static final int MAX_STAT_BYTES = 16 * 1024;
    private static final Set<java.nio.file.OpenOption> READ_NOFOLLOW =
            Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);

    public record MountInfoSnapshot(
            LinuxProcStatParser.ProcessIdentity processIdentity,
            String content) {
        public MountInfoSnapshot {
            Objects.requireNonNull(processIdentity, "processIdentity");
            Objects.requireNonNull(content, "content");
        }
    }

    public record Snapshot(
            LinuxProcStatParser.ProcessIdentity processIdentity,
            CgroupV2PathResolver.Resolution resolution) {
        public Snapshot {
            Objects.requireNonNull(processIdentity, "processIdentity");
            Objects.requireNonNull(resolution, "resolution");
        }
    }

    private final LinuxProcStatParser statParser;
    private final CgroupV2PathResolver resolver;

    public ProcfsCgroupMetadataReader() {
        this(new LinuxProcStatParser(), new CgroupV2PathResolver());
    }

    public ProcfsCgroupMetadataReader(
            LinuxProcStatParser statParser,
            CgroupV2PathResolver resolver) {
        this.statParser = Objects.requireNonNull(statParser, "statParser");
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    /**
     * Reads stat, cgroup and mountinfo relative to one open /proc/<pid> handle.
     * The before/after stat comparison detects observed PID replacement while
     * the metadata is acquired. Callers must still re-inspect Podman and invoke
     * PodmanContainerIdentityVerifier.verifyStillBound after all dependent
     * resource reads.
     */
    public Snapshot capture(long pid) throws IOException {
        if (pid <= 0) throw new IllegalArgumentException("PID must be positive");
        try (SecureDirectoryStream<Path> root = openSecureRoot()) {
            List<SecureDirectoryStream<Path>> opened = new ArrayList<>();
            try {
                SecureDirectoryStream<Path> proc = descend(root, Path.of("proc"), opened);
                SecureDirectoryStream<Path> process = descend(
                        proc, Path.of(Long.toString(pid)), opened);

                LinuxProcStatParser.ProcessIdentity before =
                        statParser.parse(readAscii(process, "stat", MAX_STAT_BYTES), pid);
                String cgroup = readAscii(process, "cgroup", MAX_CGROUP_BYTES);
                String mountInfo = readAscii(process, "mountinfo", MAX_MOUNTINFO_BYTES);
                LinuxProcStatParser.ProcessIdentity after =
                        statParser.parse(readAscii(process, "stat", MAX_STAT_BYTES), pid);
                if (!before.equals(after)) {
                    throw new IllegalStateException("Process identity changed while procfs metadata was read");
                }

                CgroupV2PathResolver.Resolution resolution = resolver.resolve(mountInfo, cgroup);
                return new Snapshot(after, resolution);
            } finally {
                closeReverse(opened);
            }
        }
    }

    /**
     * Reads the inspector process's mountinfo through its numeric procfs
     * directory handle. This is used to compare namespace-local mount records;
     * it does not prove the identity of a later filesystem open.
     */
    public MountInfoSnapshot readMountInfo(long pid) throws IOException {
        if (pid <= 0) throw new IllegalArgumentException("PID must be positive");
        try (SecureDirectoryStream<Path> root = openSecureRoot()) {
            List<SecureDirectoryStream<Path>> opened = new ArrayList<>();
            try {
                SecureDirectoryStream<Path> proc = descend(root, Path.of("proc"), opened);
                SecureDirectoryStream<Path> process = descend(
                        proc, Path.of(Long.toString(pid)), opened);
                LinuxProcStatParser.ProcessIdentity before =
                        statParser.parse(readAscii(process, "stat", MAX_STAT_BYTES), pid);
                String mountInfo = readAscii(process, "mountinfo", MAX_MOUNTINFO_BYTES);
                LinuxProcStatParser.ProcessIdentity after =
                        statParser.parse(readAscii(process, "stat", MAX_STAT_BYTES), pid);
                if (!before.equals(after)) {
                    throw new IllegalStateException("Process identity changed while mountinfo was read");
                }
                return new MountInfoSnapshot(after, mountInfo);
            } finally {
                closeReverse(opened);
            }
        }
    }

    private static SecureDirectoryStream<Path> openSecureRoot() throws IOException {
        DirectoryStream<Path> stream = Files.newDirectoryStream(Path.of("/"));
        if (!(stream instanceof SecureDirectoryStream<?> secure)) {
            stream.close();
            throw new IllegalStateException("Filesystem provider does not support secure procfs directory streams");
        }
        @SuppressWarnings("unchecked")
        SecureDirectoryStream<Path> typed = (SecureDirectoryStream<Path>) secure;
        return typed;
    }

    private static SecureDirectoryStream<Path> descend(
            SecureDirectoryStream<Path> parent,
            Path component,
            List<SecureDirectoryStream<Path>> opened) throws IOException {
        if (component.isAbsolute() || component.getNameCount() != 1
                || component.toString().equals(".") || component.toString().equals("..")) {
            throw new IllegalArgumentException("Unsafe procfs path component");
        }
        BasicFileAttributeView view = parent.getFileAttributeView(
                component, BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) throw new IllegalStateException("Cannot inspect procfs directory without following links");
        BasicFileAttributes attributes = view.readAttributes();
        if (!attributes.isDirectory() || attributes.isSymbolicLink()) {
            throw new IllegalArgumentException("Procfs path component is not a real directory");
        }
        SecureDirectoryStream<Path> child = parent.newDirectoryStream(component, LinkOption.NOFOLLOW_LINKS);
        opened.add(child);
        return child;
    }

    private static String readAscii(
            SecureDirectoryStream<Path> directory,
            String name,
            int maximumBytes) throws IOException {
        Path file = Path.of(name);
        BasicFileAttributeView view = directory.getFileAttributeView(
                file, BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) throw new IllegalStateException("Cannot inspect procfs entry without following links");
        BasicFileAttributes attributes = view.readAttributes();
        if (!attributes.isRegularFile() || attributes.isSymbolicLink()) {
            throw new IllegalArgumentException("Procfs entry is not a regular no-follow file: " + name);
        }
        try (SeekableByteChannel channel = directory.newByteChannel(file, READ_NOFOLLOW)) {
            ByteBuffer buffer = ByteBuffer.allocate(maximumBytes + 1);
            while (buffer.hasRemaining()) {
                int count = channel.read(buffer);
                if (count < 0) break;
                if (count == 0) throw new IOException("Procfs read made no progress: " + name);
            }
            if (buffer.position() > maximumBytes) {
                throw new IllegalArgumentException("Procfs entry exceeds byte limit: " + name);
            }
            buffer.flip();
            byte[] bytes = new byte[buffer.remaining()];
            buffer.get(bytes);
            for (byte value : bytes) {
                if (value == 0 || (value & 0x80) != 0) {
                    throw new IllegalArgumentException("Procfs entry contains NUL or non-ASCII bytes: " + name);
                }
            }
            String value = new String(bytes, StandardCharsets.US_ASCII);
            if (value.isEmpty()) throw new IllegalArgumentException("Procfs entry is empty: " + name);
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
}
