package tech.kayys.wayang.generator.planner.lock;

import java.util.Objects;

/** One typed node in the exact, resolved source-generation dependency order. */
public record DependencyNode(Kind kind, String id) {
    public enum Kind { PROVIDER, TEMPLATE_PACK }

    public DependencyNode {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(id, "id");
        if (id.isBlank()) throw new IllegalArgumentException("Dependency node id must not be blank");
    }
}
