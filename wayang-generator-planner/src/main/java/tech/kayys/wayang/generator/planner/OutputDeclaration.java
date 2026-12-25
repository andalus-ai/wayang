package tech.kayys.wayang.generator.planner;

import tech.kayys.wayang.generator.spi.PlannedOutput;

import java.util.Objects;

/** Typed output allowlist entry copied from a schema-validated, trusted provider manifest. */
public record OutputDeclaration(String pathPattern, String artifactKind,
                                PlannedOutput.Ownership ownership,
                                PlannedOutput.Reconciliation reconciliation) {
    public OutputDeclaration {
        Objects.requireNonNull(pathPattern, "pathPattern");
        Objects.requireNonNull(artifactKind, "artifactKind");
        Objects.requireNonNull(ownership, "ownership");
        Objects.requireNonNull(reconciliation, "reconciliation");
        if (pathPattern.isBlank() || pathPattern.startsWith("/") || pathPattern.indexOf(92) >= 0
                || pathPattern.length() > 240) {
            throw new IllegalArgumentException("pathPattern must be a safe relative glob");
        }
        for (String segment : pathPattern.split("/", -1)) {
            if (segment.isBlank() || segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException("pathPattern contains an unsafe path segment");
            }
        }
        if (!artifactKind.matches("[a-z][a-z0-9.-]{1,63}")) {
            throw new IllegalArgumentException("artifactKind must be a stable lowercase identifier");
        }
        GlobPattern.compile(pathPattern);
    }
}
