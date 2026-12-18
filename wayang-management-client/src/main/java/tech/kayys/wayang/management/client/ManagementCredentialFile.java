package tech.kayys.wayang.management.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Optional;
import java.util.Set;

/**
 * Small JDK-only credential-file primitive shared by the management CLI and Quarkus host adapter.
 * The caller owns the path and must keep its parent directory on persistent, access-controlled storage.
 */
public final class ManagementCredentialFile {
    private static final Set<PosixFilePermission> FILE_MODE = Set.of(
            PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
    private static final Set<PosixFilePermission> DIR_MODE = Set.of(
            PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE);

    private final Path target;

    public ManagementCredentialFile(Path path) {
        if (path == null) throw new IllegalArgumentException("credential path is required");
        this.target = path.toAbsolutePath().normalize();
    }

    public synchronized Optional<String> load() throws IOException {
        rejectSymbolicLink();
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) return Optional.empty();
        if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Management credential path is not a regular file");
        }
        String token = Files.readString(target, StandardCharsets.UTF_8).trim();
        return token.isEmpty() ? Optional.empty() : Optional.of(token);
    }

    public synchronized void save(String token) throws IOException {
        if (token == null || token.isBlank() || token.indexOf('\\n') >= 0 || token.indexOf('\\r') >= 0) {
            throw new IllegalArgumentException("registration token must be a non-blank single-line value");
        }
        rejectSymbolicLink();
        Path parent = target.getParent();
        if (parent == null) throw new IOException("Management credential file must have a parent directory");
        Files.createDirectories(parent);
        setPermissionsIfSupported(parent, DIR_MODE);
        Path temporary = Files.createTempFile(parent, ".wayang-management-", ".tmp");
        try {
            setPermissionsIfSupported(temporary, FILE_MODE);
            Files.writeString(temporary, token, StandardCharsets.UTF_8);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
            setPermissionsIfSupported(target, FILE_MODE);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public synchronized void clear() throws IOException {
        rejectSymbolicLink();
        Files.deleteIfExists(target);
    }

    private void rejectSymbolicLink() throws IOException {
        if (Files.isSymbolicLink(target)) {
            throw new IOException("Management credential path must not be a symbolic link");
        }
    }

    private static void setPermissionsIfSupported(Path path, Set<PosixFilePermission> permissions) throws IOException {
        try {
            Files.setPosixFilePermissions(path, permissions);
        } catch (UnsupportedOperationException ignored) {
            // Windows and some mounted filesystems do not expose POSIX permissions; enforce ACLs externally.
        }
    }
}
