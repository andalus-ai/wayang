package tech.kayys.wayang.generator.spi;

import java.util.Objects;

/** One concrete output path selected by planning; it must be covered by the verified manifest allowlist. */
public record PlannedOutput(String relativePath, String artifactKind, Ownership ownership,
                            Reconciliation reconciliation) {
    public PlannedOutput {
        Objects.requireNonNull(relativePath, "relativePath");
        Objects.requireNonNull(artifactKind, "artifactKind");
        Objects.requireNonNull(ownership, "ownership");
        Objects.requireNonNull(reconciliation, "reconciliation");
        if (relativePath.isBlank() || relativePath.startsWith("/") || relativePath.contains("\\\\")
                || relativePath.endsWith("/") || relativePath.length() > 240) {
            throw new IllegalArgumentException("relativePath must be a concrete safe relative file path");
        }
        for (String segment : relativePath.split("/", -1)) {
            if (segment.isBlank() || segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException("relativePath contains an unsafe path segment");
            }
        }
        if (!artifactKind.matches("[a-z][a-z0-9.-]{1,63}")) {
            throw new IllegalArgumentException("artifactKind must be a stable lowercase identifier");
        }
    }

    public enum Ownership { GENERATED, SHARED }
    public enum Reconciliation { REPLACE_IF_UNCHANGED, STRUCTURED_MERGE, REGION_MERGE, APPEND_ONLY, MANUAL_REVIEW }
}
