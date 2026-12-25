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
        if (!artifactKind.matches("[a-z][a-z0-9.-]{1,63}")) {
            throw new IllegalArgumentException("artifactKind must be a stable lowercase identifier");
        }
        if (!sha256.matches("[a-f0-9]{64}")) {
            throw new IllegalArgumentException("sha256 must be 64 lowercase hexadecimal characters");
        }
        if (sizeBytes < 0 || relativePath.length() > 240 || relativePath.startsWith("/")
                || relativePath.indexOf(92) >= 0) {
            throw new IllegalArgumentException("Invalid size or unsafe relativePath");
        }
        for (String segment : relativePath.split("/", -1)) {
            if (segment.isBlank() || segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException("relativePath contains an unsafe path segment");
            }
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
