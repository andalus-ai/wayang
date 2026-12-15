package tech.kayys.wayang.rest;

import java.io.IOException;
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
 * Bounded, read-only verification of the quarantine layout {@code <root>/<prefix>/<sha256>}.
 * It never follows symbolic links and never changes quarantine contents.
 */
public final class FileSystemReleaseArchiveQuarantineInventory {
    public enum Classification { VALID_OBJECT, CORRUPT_OBJECT, UNVERIFIABLE_OBJECT, UNEXPECTED_ENTRY }

    public record Limits(int maxEntries, long maxObjectBytes, long maxTotalBytes) {
        public Limits {
            if (maxEntries < 1 || maxObjectBytes < 1 || maxTotalBytes < 1) {
                throw new IllegalArgumentException("All quarantine inventory limits must be positive");
            }
        }
    }

    public record Finding(String relativePath, Classification classification,
            String expectedSha256, String actualSha256, long sizeBytes, String detail) { }

    public record Report(boolean complete, int entriesVisited, long bytesRead, List<Finding> findings) {
        public Report { findings = List.copyOf(findings); }
    }

    private final Path root;
    private final Limits limits;

    public FileSystemReleaseArchiveQuarantineInventory(Path root, Limits limits) {
        if (root == null) throw new IllegalArgumentException("Quarantine root is required");
        this.root = root.toAbsolutePath().normalize();
        this.limits = java.util.Objects.requireNonNull(limits, "limits");
    }

    public Report scan() {
        State state = new State();
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            state.findings.add(new Finding(".", Classification.UNEXPECTED_ENTRY, null, null, 0,
                    "Quarantine root does not exist; inventory is unavailable"));
            state.complete = false;
            return report(state);
        }
        if (Files.isSymbolicLink(root) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            state.findings.add(new Finding(".", Classification.UNEXPECTED_ENTRY, null, null, 0,
                    "Quarantine root is not a non-symbolic directory"));
            state.complete = false;
            state.entries = 1;
            return report(state);
        }
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                    if (directory.equals(root)) return FileVisitResult.CONTINUE;
                    if (!count(directory)) return FileVisitResult.TERMINATE;
                    Path relative = root.relativize(directory);
                    if (!attributes.isDirectory() || attributes.isSymbolicLink()
                            || relative.getNameCount() != 1
                            || !relative.getName(0).toString().matches("[0-9a-f]{2}")) {
                        // The subtree is intentionally not traversed, so the inventory is not exhaustive.
                        state.complete = false;
                        unexpected(directory, "Directory does not match the quarantine digest-prefix layout");
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                    if (!count(file)) return FileVisitResult.TERMINATE;
                    if (attributes.isSymbolicLink() || !attributes.isRegularFile()) {
                        state.findings.add(new Finding(relative(file), Classification.UNEXPECTED_ENTRY,
                                null, null, 0, "Quarantine entry is not a regular file"));
                        return FileVisitResult.CONTINUE;
                    }
                    inspect(file, attributes.size());
                    return state.complete ? FileVisitResult.CONTINUE : FileVisitResult.TERMINATE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException failure) {
                    state.complete = false;
                    state.findings.add(new Finding(relative(file), Classification.UNEXPECTED_ENTRY,
                            null, null, 0, "Entry could not be inspected: " + failure.getClass().getSimpleName()));
                    return FileVisitResult.CONTINUE;
                }

                private boolean count(Path path) {
                    if (state.entries >= limits.maxEntries()) {
                        state.complete = false;
                        return false;
                    }
                    state.entries++;
                    return true;
                }

                private void unexpected(Path path, String detail) {
                    state.findings.add(new Finding(relative(path), Classification.UNEXPECTED_ENTRY,
                            null, null, 0, detail));
                }

                private void inspect(Path path, long size) {
                    String expected = expectedDigest(path);
                    if (expected == null) {
                        unexpected(path, "File path does not match the quarantine digest layout");
                        return;
                    }
                    if (size < 1 || size > limits.maxObjectBytes()) {
                        state.findings.add(new Finding(relative(path), Classification.CORRUPT_OBJECT,
                                expected, null, size, "Object size is outside the configured per-object bound"));
                        return;
                    }
                    if (state.bytes + size > limits.maxTotalBytes()) {
                        state.complete = false;
                        return;
                    }
                    try {
                        MessageDigest digest = MessageDigest.getInstance("SHA-256");
                        long readTotal = 0;
                        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                            byte[] buffer = new byte[8192];
                            int read;
                            while ((read = input.read(buffer)) != -1) {
                                readTotal += read;
                                state.bytes += read;
                                if (readTotal > limits.maxObjectBytes() || state.bytes > limits.maxTotalBytes()) {
                                    state.complete = false;
                                    return;
                                }
                                digest.update(buffer, 0, read);
                            }
                        }
                        String actual = HexFormat.of().formatHex(digest.digest());
                        boolean valid = readTotal == size && expected.equals(actual);
                        state.findings.add(new Finding(relative(path),
                                valid ? Classification.VALID_OBJECT : Classification.CORRUPT_OBJECT,
                                expected, actual, readTotal,
                                valid ? "Content digest matches quarantine path"
                                        : "Content digest or observed size does not match quarantine path"));
                    } catch (IOException | NoSuchAlgorithmException failure) {
                        // A failed read is not proof of corruption: the bytes were not verifiable.
                        state.complete = false;
                        state.findings.add(new Finding(relative(path), Classification.UNVERIFIABLE_OBJECT,
                                expected, null, size,
                                "Object could not be verified: " + failure.getClass().getSimpleName()));
                    }
                }

                private String expectedDigest(Path path) {
                    Path relative = root.relativize(path);
                    if (relative.getNameCount() != 2) return null;
                    String prefix = relative.getName(0).toString();
                    String filename = relative.getName(1).toString();
                    if (!prefix.matches("[0-9a-f]{2}") || !filename.matches("[0-9a-f]{64}")) return null;
                    return filename.startsWith(prefix) ? filename : null;
                }

                private String relative(Path path) { return root.relativize(path).toString(); }
            });
        } catch (IOException failure) {
            state.complete = false;
            state.findings.add(new Finding(".", Classification.UNEXPECTED_ENTRY, null, null, 0,
                    "Quarantine inventory failed: " + failure.getClass().getSimpleName()));
        }
        return report(state);
    }

    private Report report(State state) {
        return new Report(state.complete, state.entries, state.bytes, state.findings);
    }

    private static final class State {
        private boolean complete = true;
        private int entries;
        private long bytes;
        private final List<Finding> findings = new ArrayList<>();
    }
}
