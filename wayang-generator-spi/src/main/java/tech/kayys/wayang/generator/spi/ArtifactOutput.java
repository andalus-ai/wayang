package tech.kayys.wayang.generator.spi;

import java.util.Objects;

/** A named intermediate artifact backed by one concrete planned file output. */
public record ArtifactOutput(String artifactId, String artifactKind, String relativePath) {
    public ArtifactOutput {
        Objects.requireNonNull(artifactId, "artifactId");
        Objects.requireNonNull(artifactKind, "artifactKind");
        Objects.requireNonNull(relativePath, "relativePath");
        if (!artifactId.matches("[a-z][a-z0-9.-]{0,63}")) {
            throw new IllegalArgumentException("artifactId must be a stable lowercase identifier");
        }
        if (!artifactKind.matches("[a-z][a-z0-9.-]{1,63}")) {
            throw new IllegalArgumentException("artifactKind must be a stable lowercase identifier");
        }
        if (relativePath.isBlank() || relativePath.startsWith("/") || relativePath.indexOf(92) >= 0
                || relativePath.endsWith("/") || relativePath.length() > 240) {
            throw new IllegalArgumentException("relativePath must be a concrete safe relative file path");
        }
        for (String segment : relativePath.split("/", -1)) {
            if (segment.isBlank() || segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException("relativePath contains an unsafe path segment");
            }
        }
    }
}
