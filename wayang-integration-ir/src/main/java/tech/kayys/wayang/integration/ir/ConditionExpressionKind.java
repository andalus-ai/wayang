package tech.kayys.wayang.integration.ir;

/** Portable, non-scriptable predicates supported by the Integration IR. */
public enum ConditionExpressionKind {
    HEADER_EQUALS,
    HEADER_NOT_EQUALS,
    HEADER_EXISTS,
    HEADER_CONTAINS,
    HEADER_STARTS_WITH,
    BODY_JSON_PATH_EQUALS,
    BODY_JSON_PATH_EXISTS,
    BODY_JSON_PATH_NUMBER_GREATER_THAN,
    BODY_JSON_PATH_NUMBER_LESS_THAN,
    BODY_JSON_PATH_NUMBER_BETWEEN;

    public boolean isHeaderPredicate() {
        return name().startsWith("HEADER_");
    }

    public boolean isBodyJsonPredicate() {
        return name().startsWith("BODY_JSON_PATH_");
    }

    public boolean isBodyJsonNumericPredicate() {
        return this == BODY_JSON_PATH_NUMBER_GREATER_THAN
                || this == BODY_JSON_PATH_NUMBER_LESS_THAN
                || this == BODY_JSON_PATH_NUMBER_BETWEEN;
    }
}
