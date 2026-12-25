package tech.kayys.wayang.rest;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * Bounded, read-only inventory of the filesystem release archive layout.
 *
 * <p>This scanner never follows symbolic links and never changes the archive tree. Its results are observations,
 * not authorization to repair or delete an object.</p>
 */
public final class FileSystemReleaseArchiveInventory {

    public enum Classification {
        VALID_OBJECT,
        CORRUPT_OBJECT,
        UNEXPECTED_ENTRY
    }

    public record Limits(int maxEntries, long maxObjectBytes, long maxTotalBytes) {
        public Limits {
            if (maxEntries < 1 || maxObjectBytes < 1 || maxTotalBytes < 1) {
                throw new IllegalArgumentException("All inventory limits must be positive");
            }
        }
    }

    public record Finding(String relativePath, Classification classification,
            String expectedSha256, String actualSha256, long sizeBytes, String detail) {
    }

    public record Report(boolean complete, int entriesVisited, long bytesRead, List<Finding> findings) {
        public Report {
            findings = List.copyOf(findings);
        }
    }

    private final Path root;
    private final Limits limits;

    public FileSystemReleaseArchiveInventory(Path root, Limits limits) {
        if (root == null) throw new IllegalArgumentException("Archive root is required");
        this.root = root.toAbsolutePath().normalize();
        this.limits = java.util.Objects.requireNonNull(limits, "limits");
    }

    public Report scan() {
        List<Finding> findings = new ArrayList<>();
        ScanState state = new ScanState(findings);
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            findings.add(new Finding(".", Classification.UNEXPECTED_ENTRY, null, null, 0,
                    "Archive root does not exist; filesystem inventory is unavailable"));
            return new Report(false, 0, 0, findings);
        }
        try {
            if (Files.isSymbolicLink(root) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
                findings.add(new Finding(".", Classification.UNEXPECTED_ENTRY, null, null, 0,
                        "Archive root is not a non-symbolic directory"));
                return new Report(false, 1, 0, findings);
            }
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attrs) {
                    if (directory.equals(root)) return FileVisitResult.CONTINUE;
                    if (!attrs.isDirectory() || attrs.isSymbolicLink()) {
                        addUnexpected(directory, "Directory entry is not a regular directory");
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    int depth = root.relativize(directory).getNameCount();
                    if (depth > 2 || !validPrefixDirectory(directory, depth)) {
                        addUnexpected(directory, "Directory does not match the two-level digest layout");
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return countEntry(directory) ? FileVisitResult.CONTINUE : FileVisitResult.TERMINATE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (!countEntry(file)) return FileVisitResult.TERMINATE;
                    if (attrs.isSymbolicLink() || !attrs.isRegularFile()) {
                        findings.add(new Finding(relative(file), Classification.UNEXPECTED_ENTRY, null, null, 0,
                                "Entry is not a regular file"));
                        return FileVisitResult.CONTINUE;
                    }
                    inspectObject(file, attrs.size());
                    return state.complete ? FileVisitResult.CONTINUE : FileVisitResult.TERMINATE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException failure) {
                    state.complete = false;
                    addUnexpected(file, "Entry could not be inspected: " + failure.getClass().getSimpleName());
                    return FileVisitResult.CONTINUE;
                }

                private boolean countEntry(Path path) {
                    if (state.entriesVisited >= limits.maxEntries()) {
                        state.complete = false;
                        return false;
                    }
                    state.entriesVisited++;
                    return true;
                }

                private void addUnexpected(Path path, String detail) {
                    if (!countEntry(path)) return;
                    findings.add(new Finding(relative(path), Classification.UNEXPECTED_ENTRY, null, null, 0, detail));
                }

                private void inspectObject(Path path, long size) {
                    String digest = expectedDigest(path);
                    if (digest == null) {
                        findings.add(new Finding(relative(path), Classification.UNEXPECTED_ENTRY, null, null, size,
                                "File path does not match the supported digest layout"));
                        return;
                    }
                    if (size < 1 || size > limits.maxObjectBytes()) {
                        findings.add(new Finding(relative(path), Classification.CORRUPT_OBJECT, digest, null, size,
                                "Object size is outside the configured per-object bound"));
                        return;
                    }
                    if (state.bytesRead + size > limits.maxTotalBytes()) {
                        state.complete = false;
                        return;
                    }
                    try {
                        MessageDigest sha = MessageDigest.getInstance("SHA-256");
                        long readTotal = 0;
                        try (InputStream input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                            byte[] buffer = new byte[8192];
                            int read;
                            while ((read = input.read(buffer)) != -1) {
                                readTotal += read;
                                state.bytesRead += read;
                                if (readTotal > limits.maxObjectBytes()
                                        || state.bytesRead > limits.maxTotalBytes()) {
                                    state.complete = false;
                                    return;
                                }
                                sha.update(buffer, 0, read);
                            }
                        }
                        String actual = HexFormat.of().formatHex(sha.digest());
                        boolean valid = readTotal == size && digest.equals(actual);
                        findings.add(new Finding(relative(path),
                                valid ? Classification.VALID_OBJECT : Classification.CORRUPT_OBJECT,
                                digest, actual, readTotal,
                                valid ? "Content digest matches its path" : "Content digest or observed size does not match its path"));
                    } catch (IOException | NoSuchAlgorithmException failure) {
                        findings.add(new Finding(relative(path), Classification.CORRUPT_OBJECT, digest, null, size,
                                "Object could not be verified: " + failure.getClass().getSimpleName()));
                    }
                }

                private String expectedDigest(Path path) {
                    Path relative = root.relativize(path);
                    if (relative.getNameCount() != 3) return null;
                    String first = relative.getName(0).toString();
                    String second = relative.getName(1).toString();
                    String filename = relative.getName(2).toString();
                    if (!first.matches("[0-9a-f]{2}") || !second.matches("[0-9a-f]{2}")
                            || !filename.matches("[0-9a-f]{64}\\.zip")) return null;
                    String digest = filename.substring(0, 64);
                    return digest.startsWith(first + second) ? digest : null;
                }

                private boolean validPrefixDirectory(Path directory, int depth) {
                    Path relative = root.relativize(directory);
                    String segment = relative.getFileName().toString();
                    if (!segment.matches("[0-9a-f]{2}")) return false;
                    if (depth == 1) return true;
                    String first = relative.getName(0).toString();
                    return segment.equals(relative.getName(1).toString())
                            && Files.isDirectory(root.resolve(first), LinkOption.NOFOLLOW_LINKS);
                }

                private String relative(Path path) {
                    return root.relativize(path).toString().replace(path.getFileSystem().getSeparator(), "/");
                }
            });
        } catch (IOException failure) {
            state.complete = false;
            findings.add(new Finding(".", Classification.UNEXPECTED_ENTRY, null, null, 0,
                    "Archive inventory traversal failed: " + failure.getClass().getSimpleName()));
        }
        return new Report(state.complete, state.entriesVisited, state.bytesRead, findings);
    }

    private static final class ScanState {
        private final List<Finding> findings;
        private int entriesVisited;
        private long bytesRead;
        private boolean complete = true;

        private ScanState(List<Finding> findings) {
            this.findings = findings;
        }
    }
}
