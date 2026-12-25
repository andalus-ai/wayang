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
 * Reads Linux process start-time identity from procfs using handle-relative,
 * no-follow operations. This detects PID reuse when callers revalidate after
 * an inspection interval; it is not a pidfd and does not pin process lifetime.
 */
public final class ProcfsProcessIdentityReader {
    private static final int MAX_STAT_BYTES = 16 * 1024;
    private static final Set<java.nio.file.OpenOption> READ_NOFOLLOW =
            Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
    private final LinuxProcStatParser parser;

    public ProcfsProcessIdentityReader() {
        this(new LinuxProcStatParser());
    }

    public ProcfsProcessIdentityReader(LinuxProcStatParser parser) {
        this.parser = Objects.requireNonNull(parser, "parser");
    }

    public LinuxProcStatParser.ProcessIdentity capture(long pid) throws IOException {
        if (pid <= 0) throw new IllegalArgumentException("PID must be positive");
        try (SecureDirectoryStream<Path> root = openSecureRoot()) {
            List<SecureDirectoryStream<Path>> opened = new ArrayList<>();
            try {
                SecureDirectoryStream<Path> proc = descend(root, Path.of("proc"), opened);
                SecureDirectoryStream<Path> process = descend(proc, Path.of(Long.toString(pid)), opened);
                String stat = readStat(process);
                return parser.parse(stat, pid);
            } finally {
                closeReverse(opened);
            }
        }
    }

    public void verifyUnchanged(LinuxProcStatParser.ProcessIdentity expected) throws IOException {
        Objects.requireNonNull(expected, "expected");
        LinuxProcStatParser.ProcessIdentity actual = capture(expected.pid());
        if (!expected.equals(actual)) {
            throw new IllegalStateException("Process identity changed during inspection (PID reuse or process replacement)");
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
            SecureDirectoryStream<Path> parent, Path component,
            List<SecureDirectoryStream<Path>> opened) throws IOException {
        if (component.isAbsolute() || component.getNameCount() != 1
                || component.toString().equals(".") || component.toString().equals("..")) {
            throw new IllegalArgumentException("Unsafe procfs path component");
        }
        BasicFileAttributeView view = parent.getFileAttributeView(
                component, BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) throw new IllegalStateException("Cannot inspect procfs path without following links");
        BasicFileAttributes attributes = view.readAttributes();
        if (!attributes.isDirectory() || attributes.isSymbolicLink()) {
            throw new IllegalArgumentException("Procfs process path is not a real directory");
        }
        SecureDirectoryStream<Path> child = parent.newDirectoryStream(component, LinkOption.NOFOLLOW_LINKS);
        opened.add(child);
        return child;
    }

    private static String readStat(SecureDirectoryStream<Path> process) throws IOException {
        Path name = Path.of("stat");
        BasicFileAttributeView view = process.getFileAttributeView(
                name, BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) throw new IllegalStateException("Cannot inspect proc stat without following links");
        BasicFileAttributes attributes = view.readAttributes();
        if (!attributes.isRegularFile() || attributes.isSymbolicLink()) {
            throw new IllegalArgumentException("Proc stat entry is not a regular no-follow file");
        }
        try (SeekableByteChannel channel = process.newByteChannel(name, READ_NOFOLLOW)) {
            ByteBuffer buffer = ByteBuffer.allocate(MAX_STAT_BYTES + 1);
            while (buffer.hasRemaining()) {
                int count = channel.read(buffer);
                if (count < 0) break;
                if (count == 0) throw new IOException("Proc stat read made no progress");
            }
            if (buffer.position() > MAX_STAT_BYTES) {
                throw new IllegalArgumentException("Proc stat record exceeds the byte limit");
            }
            buffer.flip();
            byte[] bytes = new byte[buffer.remaining()];
            buffer.get(bytes);
            for (byte value : bytes) {
                if (value == 0 || (value & 0x80) != 0) {
                    throw new IllegalArgumentException("Proc stat contains NUL or non-ASCII bytes");
                }
            }
            return new String(bytes, StandardCharsets.US_ASCII).stripTrailing();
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
