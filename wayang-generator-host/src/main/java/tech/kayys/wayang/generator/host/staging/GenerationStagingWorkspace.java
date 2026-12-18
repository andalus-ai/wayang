package tech.kayys.wayang.generator.host.staging;

import tech.kayys.wayang.generator.spi.OutputReceipt;
import tech.kayys.wayang.generator.spi.OutputSink;
import tech.kayys.wayang.generator.spi.PlannedOutput;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.text.Normalizer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Host-owned, bounded output staging area. It is deliberately not a project publisher:
 * all writes remain below a fresh private directory until a separate reconciliation
 * operation reviews and applies them.
 *
 * <p>The workspace assumes its parent is writable only by the trusted host identity.
 * It is not safe to expose this directory to an untrusted provider process directly;
 * that process must receive it through a real sandbox adapter.</p>
 */
public final class GenerationStagingWorkspace implements OutputSink, AutoCloseable {
    private static final int BUFFER_SIZE = 32 * 1024;

    public record Limits(long maxFileBytes, long maxTotalBytes, int maxFiles,
                         int maxPathDepth, int maxPathLength) {
        public Limits {
            if (maxFileBytes <= 0 || maxTotalBytes <= 0 || maxFiles <= 0
                    || maxPathDepth <= 0 || maxPathLength <= 0 || maxFileBytes > maxTotalBytes) {
                throw new IllegalArgumentException("Invalid staging workspace limits");
            }
        }
    }

    private final Path root;
    private final Limits limits;
    private final Map<String, PlannedOutput> planned;
    private final Set<String> written = new java.util.HashSet<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private long totalBytes;

    public GenerationStagingWorkspace(Path parent, Iterable<PlannedOutput> outputs, Limits limits)
            throws IOException {
        Objects.requireNonNull(parent, "parent");
        Objects.requireNonNull(outputs, "outputs");
        this.limits = Objects.requireNonNull(limits, "limits");
        Path base = parent.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(base) || !Files.isDirectory(base, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Staging parent must be an existing non-symlink directory");
        }
        requirePrivate(base);
        this.planned = new LinkedHashMap<>();
        Map<String, String> folded = new java.util.HashMap<>();
        for (PlannedOutput output : outputs) {
            Objects.requireNonNull(output, "planned output");
            validatePath(output.relativePath());
            String key = output.relativePath();
            if (planned.putIfAbsent(key, output) != null) {
                throw new IOException("Duplicate planned output: " + key);
            }
            String previous = folded.putIfAbsent(key.toLowerCase(Locale.ROOT), key);
            if (previous != null) {
                throw new IOException("Case-insensitive planned output collision: " + previous + " / " + key);
            }
        }
        if (planned.isEmpty() || planned.size() > limits.maxFiles()) {
            throw new IOException("Planned output count is empty or exceeds workspace file limit");
        }
        this.root = Files.createTempDirectory(base, "wayang-generation-");
        setPrivateDirectory(root);
    }

    public Path rootForHostInspection() throws IOException {
        ensureOpen();
        return root;
    }

    @Override
    public synchronized OutputReceipt write(PlannedOutput output, InputStream content) throws IOException {
        ensureOpen();
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(content, "content");
        validatePath(output.relativePath());
        PlannedOutput declaration = planned.get(output.relativePath());
        if (declaration == null || !declaration.equals(output)) {
            throw new IOException("Output is not an exact member of the generation plan: " + output.relativePath());
        }
        String folded = output.relativePath().toLowerCase(Locale.ROOT);
        if (written.stream().anyMatch(path -> path.toLowerCase(Locale.ROOT).equals(folded))) {
            throw new IOException("Output was already written: " + output.relativePath());
        }
        if (written.size() >= limits.maxFiles()) {
            throw new IOException("Staging workspace file count limit exceeded");
        }

        Path target = resolveSafely(output.relativePath(), true);
        MessageDigest digest = sha256();
        long fileBytes = 0;
        boolean complete = false;
        try {
            try (OutputStream stream = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                byte[] buffer = new byte[BUFFER_SIZE];
                int read;
                while ((read = content.read(buffer)) != -1) {
                    if (read == 0) throw new IOException("Generator output stream made no progress");
                    if (fileBytes > limits.maxFileBytes() - read
                            || totalBytes > limits.maxTotalBytes() - fileBytes - read) {
                        throw new IOException("Staging workspace byte limit exceeded");
                    }
                    fileBytes += read;
                    digest.update(buffer, 0, read);
                    stream.write(buffer, 0, read);
                }
            }
            String hash = HexFormat.of().formatHex(digest.digest());
            written.add(output.relativePath());
            totalBytes += fileBytes;
            complete = true;
            return new OutputReceipt(output.relativePath(), output.artifactKind(), hash, fileBytes);
        } finally {
            if (!complete) Files.deleteIfExists(target);
        }
    }

    public synchronized int writtenFileCount() {
        return written.size();
    }

    public synchronized long writtenBytes() {
        return totalBytes;
    }

    private Path resolveSafely(String relative, boolean createParents) throws IOException {
        Path current = root;
        String[] segments = relative.split("/");
        for (int i = 0; i < segments.length - 1; i++) {
            current = current.resolve(segments[i]);
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                if (Files.isSymbolicLink(current) || !Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Unsafe staging path component: " + segments[i]);
                }
            } else if (createParents) {
                Files.createDirectory(current);
                setPrivateDirectory(current);
            }
        }
        Path target = current.resolve(segments[segments.length - 1]).normalize();
        if (!target.startsWith(root) || Files.isSymbolicLink(target)) {
            throw new IOException("Staging output escapes workspace or is a symbolic link");
        }
        return target;
    }

    private void validatePath(String value) throws IOException {
        if (value == null || value.isBlank() || value.length() > limits.maxPathLength()
                || value.startsWith("/") || value.startsWith("//") || value.indexOf('\\') >= 0
                || value.indexOf(':') >= 0 || value.indexOf('\0') >= 0
                || !Normalizer.isNormalized(value, Normalizer.Form.NFC)) {
            throw new IOException("Invalid staging output path");
        }
        String[] segments = value.split("/", -1);
        if (segments.length > limits.maxPathDepth()) throw new IOException("Staging path depth limit exceeded");
        for (String segment : segments) {
            if (segment.isBlank() || segment.equals(".") || segment.equals("..")
                    || segment.endsWith(".") || segment.endsWith(" ")) {
                throw new IOException("Unsafe staging path segment");
            }
            for (int i = 0; i < segment.length(); i++) {
                char c = segment.charAt(i);
                if (Character.isISOControl(c)) throw new IOException("Control character in staging path");
            }
        }
    }

    private void ensureOpen() throws IOException {
        if (closed.get()) throw new IOException("Staging workspace is closed");
    }

    @Override
    public synchronized void close() throws IOException {
        if (closed.compareAndSet(false, true)) deleteTree(root);
    }

    private static void deleteTree(Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return;
        if (Files.isSymbolicLink(path)) {
            Files.delete(path);
            return;
        }
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            try (var entries = Files.newDirectoryStream(path)) {
                for (Path entry : entries) deleteTree(entry);
            }
        }
        Files.deleteIfExists(path);
    }

    private static void requirePrivate(Path directory) throws IOException {
        try {
            Set<java.nio.file.attribute.PosixFilePermission> permissions =
                    Files.getPosixFilePermissions(directory, LinkOption.NOFOLLOW_LINKS);
            if (permissions.stream().anyMatch(p -> p.name().startsWith("GROUP_") || p.name().startsWith("OTHERS_"))) {
                throw new IOException("Staging parent must not be accessible to group or others");
            }
        } catch (UnsupportedOperationException ignored) {
            // Non-POSIX ACLs are an operator-managed host boundary.
        }
    }

    private static void setPrivateDirectory(Path directory) throws IOException {
        try {
            Files.setPosixFilePermissions(directory, Set.of(
                    java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                    java.nio.file.attribute.PosixFilePermission.OWNER_WRITE,
                    java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE));
        } catch (UnsupportedOperationException ignored) {
            // Non-POSIX ACLs are an operator-managed host boundary.
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", impossible);
        }
    }
}
