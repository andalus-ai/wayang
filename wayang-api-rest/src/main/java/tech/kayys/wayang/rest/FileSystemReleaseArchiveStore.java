package tech.kayys.wayang.rest;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;

import tech.kayys.wayang.api.project.ReleaseArchiveStore;

/**
 * Immutable SHA-256-addressed release archive storage.
 *
 * <p>Objects are written and forced to a temporary file in the destination directory, then published with an
 * atomic no-replace hard link. A pre-existing object is never overwritten; it is verified before an idempotent write succeeds.</p>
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
                Files.createLink(target, temporary);
            } catch (FileAlreadyExistsException race) {
                verifyExisting(target, digest);
            } catch (UnsupportedOperationException e) {
                throw new IllegalStateException("Release archive filesystem does not support atomic no-replace publication", e);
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
            byte[] bytes = readBounded(path);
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
        try {
            ReleaseArchiveStore.verify(digest, readBounded(path));
        } catch (IllegalArgumentException corrupted) {
            throw new IllegalStateException("Existing release archive failed integrity verification", corrupted);
        }
    }

    private byte[] readBounded(Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS);
                ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            long total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new IllegalStateException("Stored release archive exceeds the configured size limit");
                }
                output.write(buffer, 0, read);
            }
            if (total == 0) throw new IllegalStateException("Stored release archive is empty");
            return output.toByteArray();
        }
    }

    private Path objectPath(String digest) {
        Path path = root.resolve(digest.substring(0, 2)).resolve(digest.substring(2, 4))
                .resolve(digest + ".zip").normalize();
        if (!path.startsWith(root)) throw new IllegalArgumentException("Invalid release archive digest path");
        return path;
    }
}
