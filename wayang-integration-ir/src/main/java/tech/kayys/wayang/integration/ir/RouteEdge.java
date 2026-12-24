package tech.kayys.wayang.integration.ir;

import java.util.Objects;

/** Directed transition with explicit, versioned branch semantics. */
public record RouteEdge(String fromNodeId, String toNodeId, String condition, BranchKind branchKind) {

    /** Backwards-compatible constructor for schema-v1/v2 edges. */
    public RouteEdge(String fromNodeId, String toNodeId, String condition) {
        this(fromNodeId, toNodeId, condition,
                condition == null ? BranchKind.NORMAL : BranchKind.CONDITION);
    }

    public RouteEdge {
        fromNodeId = required(fromNodeId, "fromNodeId");
        toNodeId = required(toNodeId, "toNodeId");
        if (condition != null && condition.isBlank()) {
            throw new IllegalArgumentException("condition must be null or non-blank");
        }
        branchKind = branchKind == null
                ? (condition == null ? BranchKind.NORMAL : BranchKind.CONDITION)
                : branchKind;
        if (branchKind == BranchKind.CONDITION && condition == null) {
            throw new IllegalArgumentException("Conditional edge requires an expressionId");
        }
        if (branchKind != BranchKind.CONDITION && condition != null) {
            throw new IllegalArgumentException("Only conditional edges may reference an expressionId");
        }
    }

    private static String required(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value;
    }
}
