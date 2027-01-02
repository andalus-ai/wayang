package tech.kayys.wayang.integration.ir;

import java.util.Objects;

/**
 * Directed transition. The legacy condition field is retained unchanged for schema v1/v2;
 * schema v3 uses a typed expression reference or an explicit default-branch marker.
 */
public record RouteEdge(
        String fromNodeId,
        String toNodeId,
        String condition,
        String conditionExpressionId,
        boolean defaultBranch) {

    /** Backwards-compatible constructor for schema-v1 and schema-v2 edges. */
    public RouteEdge(String fromNodeId, String toNodeId, String condition) {
        this(fromNodeId, toNodeId, condition, null, false);
    }

    /** Backwards-compatible constructor for unconditional schema-v1/v2 transitions. */
    public RouteEdge(String fromNodeId, String toNodeId) {
        this(fromNodeId, toNodeId, null, null, false);
    }

    public RouteEdge {
        fromNodeId = required(fromNodeId, "fromNodeId");
        toNodeId = required(toNodeId, "toNodeId");
        if (condition != null && condition.isBlank()) {
            throw new IllegalArgumentException("condition must be null or non-blank");
        }
        if (conditionExpressionId != null && conditionExpressionId.isBlank()) {
            throw new IllegalArgumentException("conditionExpressionId must be null or non-blank");
        }
        if (condition != null && (conditionExpressionId != null || defaultBranch)) {
            throw new IllegalArgumentException("Legacy condition cannot be combined with schema-v3 branch fields");
        }
        if (conditionExpressionId != null && defaultBranch) {
            throw new IllegalArgumentException("An edge cannot be both conditional and default");
        }
    }

    private static String required(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value;
    }
}
