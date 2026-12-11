package tech.kayys.wayang.store.jdbc;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * No-replace filesystem quarantine primitive based on atomic hard-link creation.
 * Active and quarantine roots must be on the same filesystem.
 */
public final class FilesystemReleaseArchiveQuarantineStore {
    public enum Outcome { MOVED, ALREADY_QUARANTINED }
    private final Path activeRoot;
    private final Path quarantineRoot;

    public FilesystemReleaseArchiveQuarantineStore(Path activeRoot, Path quarantineRoot) {
        this.activeRoot = normalizeRoot(activeRoot);
        this.quarantineRoot = normalizeRoot(quarantineRoot);
        if (this.activeRoot.equals(this.quarantineRoot)
                || this.activeRoot.startsWith(this.quarantineRoot)
                || this.quarantineRoot.startsWith(this.activeRoot)) {
            throw new IllegalArgumentException("Active and quarantine roots must be disjoint");
        }
    }

    /**
     * The relative path comes from the trusted archive-store adapter, never an HTTP request.
     * A verified quarantine link is created before the active name is removed.
     */
    public Outcome quarantine(Path relativeObjectPath, String archiveSha256) throws IOException {
        String expected = normalizeDigest(archiveSha256);
        Path relative = Objects.requireNonNull(relativeObjectPath, "relativeObjectPath");
        if (relative.isAbsolute()) throw new IllegalArgumentException("Archive path must be relative");
        Path source = activeRoot.resolve(relative).normalize();
        if (!source.startsWith(activeRoot) || source.equals(activeRoot)) {
            throw new IllegalArgumentException("Archive path escapes the active root");
        }
        rejectSymlinkAncestors(activeRoot);
        rejectSymlinkAncestors(quarantineRoot);
        if (!Files.isDirectory(activeRoot, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Active archive root is not a non-symbolic directory");
        }
        rejectSymlinkPath(activeRoot, source);
        Path target = quarantineRoot.resolve(expected.substring(0, 2)).resolve(expected).normalize();
        if (!target.startsWith(quarantineRoot)) throw new IllegalArgumentException("Invalid quarantine path");
        rejectSymlinkPath(quarantineRoot, target.getParent());
        Files.createDirectories(target.getParent());
        rejectSymlinkAncestors(quarantineRoot);
        rejectSymlinkPath(quarantineRoot, target);

        boolean sourceExists = Files.exists(source, LinkOption.NOFOLLOW_LINKS);
        boolean targetExists = Files.exists(target, LinkOption.NOFOLLOW_LINKS);
        if (!sourceExists && !targetExists) throw new IOException("Archive object is missing from both locations");
        if (sourceExists) verifyRegularDigest(source, expected);
        if (targetExists) verifyRegularDigest(target, expected);
        if (!targetExists) {
            try {
                Files.createLink(target, source); // atomic and fails rather than replacing target
            } catch (FileAlreadyExistsException raced) {
                verifyRegularDigest(target, expected);
            }
        }
        verifyRegularDigest(target, expected);
        if (Files.exists(source, LinkOption.NOFOLLOW_LINKS)) {
            verifyRegularDigest(source, expected);
            Files.delete(source);
        }
        return sourceExists ? Outcome.MOVED : Outcome.ALREADY_QUARANTINED;
    }

    private static void rejectSymlinkAncestors(Path path) throws IOException {
        Path current = path.getRoot();
        for (Path part : path) {
            current = current.resolve(part);
            if (Files.isSymbolicLink(current)) {
                throw new IOException("Symbolic links are not allowed in archive roots");
            }
        }
    }

    private static void rejectSymlinkPath(Path root, Path file) throws IOException {
        Path current = root;
        for (Path part : root.relativize(file)) {
            current = current.resolve(part);
            if (Files.isSymbolicLink(current)) throw new IOException("Symbolic links are not allowed in archive paths");
        }
    }

    private static void verifyRegularDigest(Path path, String expected) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(path)) {
            throw new IOException("Archive object is not a regular file");
        }
        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            MessageDigest digest;
            try { digest = MessageDigest.getInstance("SHA-256"); }
            catch (NoSuchAlgorithmException impossible) {
                throw new IllegalStateException("SHA-256 is unavailable", impossible);
            }
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) >= 0) digest.update(buffer, 0, read);
            if (!HexFormat.of().formatHex(digest.digest()).equals(expected)) {
                throw new IOException("Archive object digest does not match its content address");
            }
        }
    }

    private static Path normalizeRoot(Path root) {
        return Objects.requireNonNull(root, "root").toAbsolutePath().normalize();
    }

    private static String normalizeDigest(String value) {
        if (value == null || !value.matches("[0-9a-fA-F]{64}")) {
            throw new IllegalArgumentException("Archive SHA-256 must contain 64 hexadecimal characters");
        }
        return value.toLowerCase(java.util.Locale.ROOT);
    }
}
