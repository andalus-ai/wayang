package tech.kayys.wayang.integration.ir;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Closed, engine-neutral condition definition. Expression operands are data, never source code. */
public record ConditionExpression(String expressionId, ConditionExpressionKind kind,
        String headerName, String jsonPath, String expectedValue) {
    public static final int MAX_EXPRESSION_ID_LENGTH = 128;
    public static final int MAX_HEADER_NAME_LENGTH = 128;
    public static final int MAX_EXPECTED_VALUE_LENGTH = 4096;
    public static final int MAX_JSON_PATH_LENGTH = 1024;
    private static final String JSON_NUMBER =
            "-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?";
    private static final Pattern JSON_NUMBER_PATTERN = Pattern.compile(JSON_NUMBER);
    private static final Pattern JSON_NUMBER_RANGE_PATTERN = Pattern.compile(
            "\\[\\s*(" + JSON_NUMBER + ")\\s*,\\s*(" + JSON_NUMBER + ")\\s*\\]");
    private static final String JSON_PATH_PATTERN =
            "\\$(?:\\.[A-Za-z_][A-Za-z0-9_-]{0,63}|\\[(?:0|[1-9][0-9]{0,5})\\]){1,16}";

    /** Legacy four-argument constructor for header predicates; body predicates use the five-argument form. */
    public ConditionExpression(String expressionId, ConditionExpressionKind kind,
            String headerName, String expectedValue) {
        this(expressionId, kind, headerName, null, expectedValue);
    }

    public ConditionExpression {
        expressionId = required(expressionId, "expressionId");
        if (expressionId.length() > MAX_EXPRESSION_ID_LENGTH
                || !expressionId.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}")) {
            throw new IllegalArgumentException("expressionId must be a bounded identifier token");
        }
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(expectedValue, "expectedValue");
        if (expectedValue.length() > MAX_EXPECTED_VALUE_LENGTH) {
            throw new IllegalArgumentException("expectedValue exceeds the 4096-character limit");
        }
        if (kind.isHeaderPredicate()) {
            headerName = required(headerName, "headerName");
            if (headerName.length() > MAX_HEADER_NAME_LENGTH
                    || !headerName.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")) {
                throw new IllegalArgumentException("headerName must be a simple bounded header token");
            }
            if (jsonPath != null) {
                throw new IllegalArgumentException("Header predicates must not define jsonPath");
            }
            if (kind == ConditionExpressionKind.HEADER_EXISTS && !expectedValue.isEmpty()) {
                throw new IllegalArgumentException("HEADER_EXISTS must not define an expectedValue");
            }
        } else {
            if (headerName != null) {
                throw new IllegalArgumentException("JSON body predicates must not define headerName");
            }
            if (jsonPath == null || jsonPath.length() > MAX_JSON_PATH_LENGTH
                    || !jsonPath.matches(JSON_PATH_PATTERN)) {
                throw new IllegalArgumentException(
                        "jsonPath must use the bounded '$.property[index]' path grammar (maximum 16 segments)");
            }
            if (kind == ConditionExpressionKind.BODY_JSON_PATH_EXISTS && !expectedValue.isEmpty()) {
                throw new IllegalArgumentException("BODY_JSON_PATH_EXISTS must not define an expectedValue");
            }
            if (kind.isBodyJsonStringPredicate()
                    && (expectedValue.length() <= 2 || !isJsonStringLiteral(expectedValue))) {
                throw new IllegalArgumentException(kind + " requires a non-empty JSON string expectedValue");
            }
            if (kind == ConditionExpressionKind.BODY_JSON_PATH_EQUALS && !isJsonScalarLiteral(expectedValue)) {
                throw new IllegalArgumentException("BODY_JSON_PATH_EQUALS requires one valid JSON scalar expectedValue");
            }
            if (kind.isBodyJsonNumericPredicate()) {
                validateNumericOperand(kind, expectedValue);
            }
        }
    }

    private static void validateNumericOperand(ConditionExpressionKind kind, String value) {
        if (kind == ConditionExpressionKind.BODY_JSON_PATH_NUMBER_BETWEEN) {
            Matcher matcher = JSON_NUMBER_RANGE_PATTERN.matcher(value);
            if (!matcher.matches()) {
                throw new IllegalArgumentException(
                        "BODY_JSON_PATH_NUMBER_BETWEEN requires a JSON array containing exactly two numbers");
            }
            BigDecimal lower = boundedNumber(matcher.group(1));
            BigDecimal upper = boundedNumber(matcher.group(2));
            if (lower.compareTo(upper) > 0) {
                throw new IllegalArgumentException("Numeric range lower bound must not exceed its upper bound");
            }
        } else {
            boundedNumber(value);
        }
    }

    private static BigDecimal boundedNumber(String value) {
        if (value == null || value.length() > 128 || !JSON_NUMBER_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException("Numeric body predicates require a bounded JSON number literal");
        }
        BigDecimal number = new BigDecimal(value);
        if (number.precision() > 128 || Math.abs((long) number.scale()) > 128) {
            throw new IllegalArgumentException("JSON numeric precision and exponent are limited to 128");
        }
        return number;
    }

    private static boolean isJsonStringLiteral(String value) {
        return value != null && value.length() >= 2 && value.charAt(0) == '"'
                && value.charAt(value.length() - 1) == '"' && isJsonScalarLiteral(value);
    }

    private static boolean isJsonScalarLiteral(String value) {
        if ("null".equals(value) || "true".equals(value) || "false".equals(value)) return true;
        if (JSON_NUMBER_PATTERN.matcher(value).matches()) {
            try { boundedNumber(value); return true; }
            catch (IllegalArgumentException invalid) { return false; }
        }
        if (value.length() < 2 || value.charAt(0) != '"' || value.charAt(value.length() - 1) != '"') {
            return false;
        }
        for (int i = 1; i < value.length() - 1; i++) {
            char current = value.charAt(i);
            if (current == '"' || current < 0x20) return false;
            if (current == '\\') {
                if (++i >= value.length() - 1) return false;
                char escaped = value.charAt(i);
                if (escaped == '"' || escaped == '\\' || escaped == '/'
                        || escaped == 'b' || escaped == 'f' || escaped == 'n'
                        || escaped == 'r' || escaped == 't') {
                    continue;
                }
                if (escaped != 'u' || i + 4 >= value.length() - 1) return false;
                for (int digit = 1; digit <= 4; digit++) {
                    if (Character.digit(value.charAt(i + digit), 16) < 0) return false;
                }
                i += 4;
            } else if (Character.isHighSurrogate(current)) {
                if (i + 1 >= value.length() - 1 || !Character.isLowSurrogate(value.charAt(++i))) return false;
            } else if (Character.isLowSurrogate(current)) {
                return false;
            }
        }
        return true;
    }

    private static String required(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value;
    }
}
