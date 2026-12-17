package tech.kayys.wayang.generator.planner;

import java.util.Objects;

/** A node in the combined provider/template-pack dependency order. */
public record GenerationNode(Kind kind, String id) {
    public enum Kind { PROVIDER, TEMPLATE_PACK }

    public GenerationNode {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(id, "id");
        if (id.isBlank()) throw new IllegalArgumentException("id must not be blank");
    }
}
