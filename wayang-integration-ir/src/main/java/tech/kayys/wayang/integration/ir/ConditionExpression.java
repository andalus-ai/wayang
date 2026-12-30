package tech.kayys.wayang.integration.ir;

import java.util.Objects;

/** Closed, engine-neutral condition definition. Expression operands are data, never source code. */
public record ConditionExpression(String expressionId, ConditionExpressionKind kind,
        String headerName, String expectedValue) {
    public ConditionExpression {
        expressionId = required(expressionId, "expressionId");
        Objects.requireNonNull(kind, "kind");
        headerName = required(headerName, "headerName");
        Objects.requireNonNull(expectedValue, "expectedValue");
        if (!headerName.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")) {
            throw new IllegalArgumentException("headerName must be a simple bounded header token");
        }
        if (kind != ConditionExpressionKind.HEADER_EQUALS) {
            throw new IllegalArgumentException("Unsupported condition expression kind: " + kind);
        }
    }

    private static String required(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value;
    }
}
