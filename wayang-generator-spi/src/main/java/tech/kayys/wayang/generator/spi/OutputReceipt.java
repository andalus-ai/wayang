package tech.kayys.wayang.generator.spi;

import java.util.Objects;

/** Host-issued receipt for bytes safely written to the staging workspace. */
public record OutputReceipt(String relativePath, String artifactKind, String sha256, long sizeBytes) {
    public OutputReceipt {
        Objects.requireNonNull(relativePath, "relativePath");
        Objects.requireNonNull(artifactKind, "artifactKind");
        Objects.requireNonNull(sha256, "sha256");
        if (relativePath.isBlank() || relativePath.startsWith("/") || relativePath.indexOf(92) >= 0
                || relativePath.endsWith("/") || relativePath.length() > 240) {
            throw new IllegalArgumentException("relativePath must be safe and relative");
        }
        for (String segment : relativePath.split("/", -1)) {
            if (segment.isBlank() || segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException("relativePath contains an unsafe path segment");
            }
        }
        if (!artifactKind.matches("[a-z][a-z0-9.-]{1,63}")
                || !sha256.matches("[a-f0-9]{64}") || sizeBytes < 0) {
            throw new IllegalArgumentException("Invalid artifact kind, digest or size");
        }
    }
}
