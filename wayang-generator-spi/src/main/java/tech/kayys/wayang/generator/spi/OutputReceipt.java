package tech.kayys.wayang.generator.spi;

import java.util.Objects;

/** Host-issued receipt for bytes safely written to the staging workspace. */
public record OutputReceipt(String relativePath, String artifactKind, String sha256, long sizeBytes) {
    public OutputReceipt {
        Objects.requireNonNull(relativePath, "relativePath");
        Objects.requireNonNull(artifactKind, "artifactKind");
        Objects.requireNonNull(sha256, "sha256");
        if (relativePath.isBlank() || relativePath.startsWith("/") || relativePath.contains("\\\\")
                || relativePath.contains("../") || relativePath.equals("..")) {
            throw new IllegalArgumentException("relativePath must be safe and relative");
        }
        if (!sha256.matches("[a-f0-9]{64}") || sizeBytes < 0) {
            throw new IllegalArgumentException("Invalid output digest or size");
        }
    }
}
