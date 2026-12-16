package tech.kayys.wayang.generator.spi;

import java.util.Objects;

/** Read-only, content-addressed artifact made available by a dependency provider. */
public record ArtifactDescriptor(String providerId, String artifactKind, String relativePath,
                                 String sha256, long sizeBytes) {
    public ArtifactDescriptor {
        requireText(providerId, "providerId");
        requireText(artifactKind, "artifactKind");
        requireText(relativePath, "relativePath");
        Objects.requireNonNull(sha256, "sha256");
        if (!sha256.matches("[a-f0-9]{64}")) {
            throw new IllegalArgumentException("sha256 must be 64 lowercase hexadecimal characters");
        }
        if (sizeBytes < 0) {
            throw new IllegalArgumentException("sizeBytes must not be negative");
        }
        if (relativePath.startsWith("/") || relativePath.contains("\\\\")
                || relativePath.contains("../") || relativePath.equals("..")) {
            throw new IllegalArgumentException("relativePath must be a safe relative path");
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
