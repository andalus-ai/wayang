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
import java.util.Objects;
import java.util.Set;

/**
 * Captures the kernel mount-namespace object associated with a host PID.
 *
 * <p>All directory traversal is relative to secure procfs directory handles.
 * The final {@code ns/mnt} lookup intentionally follows the kernel-managed
 * procfs namespace magic link through the already-open namespace directory.
 * The opaque file key is retained in-process and compared by equality; it is
 * never parsed, serialized, or treated as a portable namespace identifier.</p>
 *
 * <p>This class only establishes namespace-object identity and process
 * stability. It does not prove cgroup mount-ID identity, authorize a path from
 * another namespace, or read cgroup controls.</p>
 */
public final class ProcfsMountNamespaceIdentityReader {
    private static final int MAX_STAT_BYTES = 16 * 1024;
    private static final Set<java.nio.file.OpenOption> READ_NOFOLLOW =
            Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);

    public record MountNamespaceIdentity(long pid, long startTimeTicks, Object namespaceFileKey) {
        public MountNamespaceIdentity {
            if (pid <= 0 || startTimeTicks <= 0) {
                throw new IllegalArgumentException("Process identity must be positive");
            }
            Objects.requireNonNull(namespaceFileKey, "namespaceFileKey");
        }
    }

    private final LinuxProcStatParser statParser;

    public ProcfsMountNamespaceIdentityReader() {
        this(new LinuxProcStatParser());
    }

    ProcfsMountNamespaceIdentityReader(LinuxProcStatParser statParser) {
        this.statParser = Objects.requireNonNull(statParser, "statParser");
    }

    /**
     * Captures /proc/{pid}/ns/mnt and rejects process identity or namespace
     * object changes observed during the capture.
     */
    public MountNamespaceIdentity capture(long pid) throws IOException {
        if (pid <= 0) throw new IllegalArgumentException("PID must be positive");

        try (SecureDirectoryStream<Path> proc = openSecureDirectory(Path.of("/proc"))) {
            try (SecureDirectoryStream<Path> process = proc.newDirectoryStream(
                    Path.of(Long.toString(pid)), LinkOption.NOFOLLOW_LINKS)) {
                String beforeStat = readText(process, "stat");
                LinuxProcStatParser.ProcessIdentity before = statParser.parse(beforeStat, pid);

                try (SecureDirectoryStream<Path> namespaces = process.newDirectoryStream(
                        Path.of("ns"), LinkOption.NOFOLLOW_LINKS)) {
                    Object beforeKey = namespaceFileKey(namespaces);
                    String afterStat = readText(process, "stat");
                    LinuxProcStatParser.ProcessIdentity after = statParser.parse(afterStat, pid);
                    Object afterKey = namespaceFileKey(namespaces);
                    if (!before.equals(after) || !beforeKey.equals(afterKey)) {
                        throw new IOException("Process or mount namespace identity changed during capture");
                    }
                    return new MountNamespaceIdentity(pid, before.startTimeTicks(), beforeKey);
                }
            }
        }
    }

    /** Captures the inspector's own mount namespace for an explicit comparison. */
    public MountNamespaceIdentity captureInspectorNamespace() throws IOException {
        return capture(ProcessHandle.current().pid());
    }

    /**
     * Fails closed unless the process and inspector resolve to the same kernel
     * mount-namespace object. Mountinfo-derived paths may only be considered
     * host-visible after this check succeeds.
     */
    public void requireSameMountNamespace(
            MountNamespaceIdentity inspector,
            MountNamespaceIdentity process) {
        Objects.requireNonNull(inspector, "inspector");
        Objects.requireNonNull(process, "process");
        if (!inspector.namespaceFileKey().equals(process.namespaceFileKey())) {
            throw new SecurityException("Target process is in a different mount namespace");
        }
    }

    /** Re-captures and compares PID, start-time ticks and namespace object identity. */
    public void verifyStillBound(MountNamespaceIdentity bound) throws IOException {
        Objects.requireNonNull(bound, "bound");
        MountNamespaceIdentity current = capture(bound.pid());
        if (!bound.equals(current)) {
            throw new SecurityException("Process mount namespace identity changed during inspection");
        }
    }

    private static Object namespaceFileKey(SecureDirectoryStream<Path> namespaces) throws IOException {
        // No NOFOLLOW_LINKS here: mnt is a procfs magic link to the kernel
        // namespace object, whose file key is the identity we need to retain.
        BasicFileAttributeView view = namespaces.getFileAttributeView(
                Path.of("mnt"), BasicFileAttributeView.class);
        if (view == null) throw new IOException("Cannot inspect mount namespace identity");
        BasicFileAttributes attributes = view.readAttributes();
        Object key = attributes.fileKey();
        if (key == null) throw new IOException("Filesystem provider exposes no namespace file identity");
        return key;
    }

    private static SecureDirectoryStream<Path> openSecureDirectory(Path path) throws IOException {
        DirectoryStream<Path> stream = Files.newDirectoryStream(path);
        if (!(stream instanceof SecureDirectoryStream<?> secure)) {
            stream.close();
            throw new IllegalStateException("Filesystem provider does not support secure procfs directory operations");
        }
        @SuppressWarnings("unchecked")
        SecureDirectoryStream<Path> typed = (SecureDirectoryStream<Path>) secure;
        return typed;
    }

    private static String readText(SecureDirectoryStream<Path> directory, String name) throws IOException {
        try (SeekableByteChannel channel = directory.newByteChannel(Path.of(name), READ_NOFOLLOW)) {
            ByteBuffer buffer = ByteBuffer.allocate(MAX_STAT_BYTES + 1);
            while (buffer.hasRemaining()) {
                int count = channel.read(buffer);
                if (count < 0) break;
                if (count == 0) throw new IOException("Procfs stat read made no progress");
            }
            if (buffer.position() > MAX_STAT_BYTES) throw new IOException("Procfs stat exceeds its byte limit");
            buffer.flip();
            byte[] bytes = new byte[buffer.remaining()];
            buffer.get(bytes);
            for (byte value : bytes) {
                if ((value & 0x80) != 0 || value == 0) {
                    throw new IOException("Procfs stat contains invalid bytes");
                }
            }
            if (bytes.length == 0) throw new IOException("Procfs stat is empty");
            return new String(bytes, StandardCharsets.US_ASCII);
        }
    }
}
