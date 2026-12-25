package tech.kayys.wayang.generator.planner.lock;

import java.util.Objects;

/** One typed node in the exact, resolved source-generation dependency order. */
public record DependencyNode(Kind kind, String id) {
    public enum Kind { PROVIDER, TEMPLATE_PACK }

    public DependencyNode {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(id, "id");
        LockedProvider.identifier(id, "dependency node id");
    }
}
