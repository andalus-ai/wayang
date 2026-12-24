package tech.kayys.wayang.integration.ir;

/** Explicit edge semantics; DEFAULT is never inferred from a magic condition string. */
public enum BranchKind {
    NORMAL,
    CONDITION,
    DEFAULT
}
