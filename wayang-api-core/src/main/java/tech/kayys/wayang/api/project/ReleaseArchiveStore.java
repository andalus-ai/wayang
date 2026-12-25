package tech.kayys.wayang.api.project;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Immutable content-addressed storage for generated release ZIP bytes. */
public interface ReleaseArchiveStore {

    /** Stores the exact archive bytes under their expected SHA-256 digest; repeated identical writes are idempotent. */
    void put(String sha256, byte[] archive);

    /** Returns a defensive byte array only after verifying the stored bytes against the requested digest. */
    Optional<byte[]> get(String sha256);

    /** Deterministic in-memory implementation for tests and embedded deployments. */
    final class InMemory implements ReleaseArchiveStore {
        private final Map<String, byte[]> archives = new LinkedHashMap<>();
        private final long maxBytes;

        public InMemory(long maxBytes) {
            if (maxBytes < 1) throw new IllegalArgumentException("maxBytes must be positive");
            this.maxBytes = maxBytes;
        }

        @Override
        public synchronized void put(String sha256, byte[] archive) {
            String digest = normalizeDigest(sha256);
            byte[] snapshot = snapshot(archive, maxBytes);
            verify(digest, snapshot);
            byte[] previous = archives.get(digest);
            if (previous != null && !MessageDigest.isEqual(previous, snapshot)) {
                throw new IllegalStateException("A release archive digest is immutable");
            }
            archives.putIfAbsent(digest, snapshot);
        }

        @Override
        public synchronized Optional<byte[]> get(String sha256) {
            String digest = normalizeDigest(sha256);
            byte[] stored = archives.get(digest);
            if (stored == null) return Optional.empty();
            try {
                verify(digest, stored);
            } catch (IllegalArgumentException corrupted) {
                throw new IllegalStateException("Stored release archive failed integrity verification", corrupted);
            }
            return Optional.of(stored.clone());
        }
    }

    static String normalizeDigest(String sha256) {
        if (sha256 == null || !sha256.matches("(?i)[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Release archive SHA-256 must contain 64 hexadecimal characters");
        }
        return sha256.toLowerCase(java.util.Locale.ROOT);
    }

    static byte[] snapshot(byte[] archive, long maxBytes) {
        if (archive == null) throw new IllegalArgumentException("Release archive is required");
        if (archive.length == 0 || archive.length > maxBytes) {
            throw new IllegalArgumentException("Release archive size must be between 1 and " + maxBytes + " bytes");
        }
        return archive.clone();
    }

    static void verify(String digest, byte[] bytes) {
        try {
            String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            if (!MessageDigest.isEqual(actual.getBytes(StandardCharsets.US_ASCII),
                    digest.getBytes(StandardCharsets.US_ASCII))) {
                throw new IllegalArgumentException("Release archive SHA-256 does not match its content");
            }
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
