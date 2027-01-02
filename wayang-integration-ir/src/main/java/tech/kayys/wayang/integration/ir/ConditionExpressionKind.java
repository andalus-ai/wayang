package tech.kayys.wayang.integration.ir;

/** Portable, non-scriptable header predicates supported by the Integration IR. */
public enum ConditionExpressionKind {
    HEADER_EQUALS,
    HEADER_NOT_EQUALS,
    HEADER_EXISTS,
    HEADER_CONTAINS,
    HEADER_STARTS_WITH
}
