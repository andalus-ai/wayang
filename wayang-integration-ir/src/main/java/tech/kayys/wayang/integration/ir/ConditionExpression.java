package tech.kayys.wayang.integration.ir;

import java.util.Objects;

/** Closed, engine-neutral condition definition. Expression operands are data, never source code. */
public record ConditionExpression(String expressionId, ConditionExpressionKind kind,
        String headerName, String expectedValue) {
    public static final int MAX_EXPRESSION_ID_LENGTH = 128;
    public static final int MAX_HEADER_NAME_LENGTH = 128;
    public static final int MAX_EXPECTED_VALUE_LENGTH = 4096;

    public ConditionExpression {
        expressionId = required(expressionId, "expressionId");
        if (expressionId.length() > MAX_EXPRESSION_ID_LENGTH
                || !expressionId.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}")) {
            throw new IllegalArgumentException("expressionId must be a bounded identifier token");
        }
        Objects.requireNonNull(kind, "kind");
        headerName = required(headerName, "headerName");
        Objects.requireNonNull(expectedValue, "expectedValue");
        if (headerName.length() > MAX_HEADER_NAME_LENGTH
                || !headerName.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")) {
            throw new IllegalArgumentException("headerName must be a simple bounded header token");
        }
        if (expectedValue.length() > MAX_EXPECTED_VALUE_LENGTH) {
            throw new IllegalArgumentException("expectedValue exceeds the 4096-character limit");
        }
        if (kind == ConditionExpressionKind.HEADER_EXISTS && !expectedValue.isEmpty()) {
            throw new IllegalArgumentException("HEADER_EXISTS must not define an expectedValue");
        }
    }

    private static String required(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value;
    }
}
