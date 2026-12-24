package tech.kayys.wayang.integration.ir;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Typed condition data. Values are operands, never executable expression source.
 * The initial contract deliberately supports only exact string equality on message headers.
 */
public record ExpressionDefinition(
        String expressionId,
        ConditionKind kind,
        String headerName,
        String expectedValue) {

    private static final Pattern HEADER_NAME =
            Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]+");

    public ExpressionDefinition {
        expressionId = required(expressionId, "expressionId");
        Objects.requireNonNull(kind, "kind");
        headerName = required(headerName, "headerName");
        Objects.requireNonNull(expectedValue, "expectedValue");
        if (!HEADER_NAME.matcher(headerName).matches()) {
            throw new IllegalArgumentException("headerName must be a valid HTTP/message header token");
        }
        if (kind != ConditionKind.HEADER_EQUALS) {
            throw new IllegalArgumentException("Unsupported condition kind: " + kind);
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
