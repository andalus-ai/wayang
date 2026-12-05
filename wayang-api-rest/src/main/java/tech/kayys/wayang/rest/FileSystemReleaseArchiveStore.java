package tech.kayys.wayang.rest;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Optional;

import tech.kayys.wayang.api.project.ReleaseArchiveStore;

/**
 * Immutable SHA-256-addressed release archive storage.
 *
 * <p>Objects are written to a temporary file in the destination directory and atomically moved into place.
 * A pre-existing object is never overwritten; it is verified before an idempotent write succeeds.</p>
 */
public final class FileSystemReleaseArchiveStore implements ReleaseArchiveStore {

    private final Path root;
    private final long maxBytes;

    public FileSystemReleaseArchiveStore(Path root, long maxBytes) {
        if (root == null) throw new IllegalArgumentException("Release archive root is required");
        if (maxBytes < 1) throw new IllegalArgumentException("maxBytes must be positive");
        this.root = root.toAbsolutePath().normalize();
        this.maxBytes = maxBytes;
        try {
            Files.createDirectories(this.root);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot initialize release archive storage", e);
        }
    }

    @Override
    public void put(String sha256, byte[] archive) {
        String digest = ReleaseArchiveStore.normalizeDigest(sha256);
        byte[] snapshot = ReleaseArchiveStore.snapshot(archive, maxBytes);
        ReleaseArchiveStore.verify(digest, snapshot);
        Path target = objectPath(digest);
        Path parent = target.getParent();
        Path temporary = null;
        try {
            Files.createDirectories(parent);
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                verifyExisting(target, digest);
                return;
            }
            temporary = Files.createTempFile(parent, ".release-", ".tmp");
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buffer = ByteBuffer.wrap(snapshot);
                while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true);
            }
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
                temporary = null;
            } catch (FileAlreadyExistsException race) {
                verifyExisting(target, digest);
            } catch (AtomicMoveNotSupportedException e) {
                throw new IllegalStateException("Release archive filesystem does not support atomic publication", e);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot persist release archive " + digest, e);
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException ignored) {
                    // A stale temporary file is not addressable as a release object.
                }
            }
        }
    }

    @Override
    public Optional<byte[]> get(String sha256) {
        String digest = ReleaseArchiveStore.normalizeDigest(sha256);
        Path path = objectPath(digest);
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return Optional.empty();
        try {
            long size = Files.size(path);
            if (size < 1 || size > maxBytes) {
                throw new IllegalStateException("Stored release archive has an invalid size");
            }
            byte[] bytes = Files.readAllBytes(path);
            try {
                ReleaseArchiveStore.verify(digest, bytes);
            } catch (IllegalArgumentException corrupted) {
                throw new IllegalStateException("Stored release archive failed integrity verification", corrupted);
            }
            return Optional.of(bytes);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read release archive " + digest, e);
        }
    }

    private void verifyExisting(Path path, String digest) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException("Release archive object path is not a regular file");
        }
        long size = Files.size(path);
        if (size < 1 || size > maxBytes) {
            throw new IllegalStateException("Existing release archive has an invalid size");
        }
        try {
            ReleaseArchiveStore.verify(digest, Files.readAllBytes(path));
        } catch (IllegalArgumentException corrupted) {
            throw new IllegalStateException("Existing release archive failed integrity verification", corrupted);
        }
    }

    private Path objectPath(String digest) {
        Path path = root.resolve(digest.substring(0, 2)).resolve(digest.substring(2, 4))
                .resolve(digest + ".zip").normalize();
        if (!path.startsWith(root)) throw new IllegalArgumentException("Invalid release archive digest path");
        return path;
    }
}
