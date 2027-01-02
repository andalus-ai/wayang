package tech.kayys.wayang.integration.camel;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.camel.Exchange;
import org.apache.camel.Predicate;
import tech.kayys.wayang.integration.ir.ConditionExpressionKind;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Evaluates a deliberately small JSON-path subset. It accepts only String message bodies,
 * bounded JSON documents, simple object properties and numeric array indexes.
 */
final class BodyJsonPathPredicate implements Predicate {
    static final int MAX_BODY_BYTES = 1_048_576;
    private static final int MAX_DEPTH = 32;
    private static final Pattern SEGMENT =
            Pattern.compile("\\.[A-Za-z_][A-Za-z0-9_-]{0,63}|\\[(?:0|[1-9][0-9]{0,5})\\]");
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .streamReadConstraints(StreamReadConstraints.builder()
                    .maxNestingDepth(MAX_DEPTH)
                    .maxStringLength(MAX_BODY_BYTES)
                    .maxNumberLength(128)
                    .build())
            .build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.USE_BIG_INTEGER_FOR_INTS);

    private final ConditionExpressionKind kind;
    private final List<PathSegment> segments;
    private final JsonNode expectedValue;

    BodyJsonPathPredicate(ConditionExpressionKind kind, String jsonPath, String expectedValue) {
        this.kind = Objects.requireNonNull(kind, "kind");
        if (expectedValue != null && expectedValue.length() > 4096) {
            throw new IllegalArgumentException("JSON body predicate expectedValue exceeds 4096 characters");
        }
        if (!kind.isBodyJsonPredicate()) throw new IllegalArgumentException("A JSON body predicate kind is required");
        this.segments = parsePath(jsonPath);
        if (kind == ConditionExpressionKind.BODY_JSON_PATH_EXISTS) {
            if (!Objects.requireNonNull(expectedValue, "expectedValue").isEmpty()) {
                throw new IllegalArgumentException("BODY_JSON_PATH_EXISTS requires an empty expectedValue");
            }
            this.expectedValue = null;
        } else {
            try {
                JsonNode parsed = JSON.readTree(Objects.requireNonNull(expectedValue, "expectedValue"));
                if (parsed == null) {
                    throw new IllegalArgumentException("JSON body predicate expectedValue must not be empty");
                }
                if (kind.isBodyJsonStringPredicate()) {
                    if (!parsed.isTextual() || parsed.textValue().isEmpty()) {
                        throw new IllegalArgumentException(kind + " requires a non-empty JSON string expectedValue");
                    }
                } else if (kind.isBodyJsonNumericPredicate()) {
                    if (kind == ConditionExpressionKind.BODY_JSON_PATH_NUMBER_BETWEEN) {
                        if (!parsed.isArray() || parsed.size() != 2
                                || !parsed.get(0).isNumber() || !parsed.get(1).isNumber()) {
                            throw new IllegalArgumentException(
                                    "BODY_JSON_PATH_NUMBER_BETWEEN requires exactly two JSON numeric bounds");
                        }
                        if (boundedDecimal(parsed.get(0)).compareTo(boundedDecimal(parsed.get(1))) > 0) {
                            throw new IllegalArgumentException("Numeric range lower bound exceeds upper bound");
                        }
                    } else if (!parsed.isNumber()) {
                        throw new IllegalArgumentException("Numeric body predicate requires a JSON number expectedValue");
                    } else {
                        boundedDecimal(parsed);
                    }
                } else if (!parsed.isValueNode()) {
                    throw new IllegalArgumentException("JSON body predicate expectedValue must be one JSON scalar");
                }
                this.expectedValue = parsed;
            } catch (IOException invalid) {
                throw new IllegalArgumentException("JSON body predicate expectedValue is not valid JSON", invalid);
            }
        }
    }

    @Override
    public boolean matches(Exchange exchange) {
        if (exchange == null || exchange.getMessage() == null) return false;
        Object body = exchange.getMessage().getBody();
        if (!(body instanceof String json)) {
            throw new IllegalArgumentException("JSON body routing requires a String message body");
        }
        if (json.length() > MAX_BODY_BYTES
                || json.getBytes(StandardCharsets.UTF_8).length > MAX_BODY_BYTES) {
            throw new IllegalArgumentException("JSON body exceeds the 1 MiB routing limit");
        }
        final JsonNode root;
        try {
            root = JSON.readTree(json);
        } catch (IOException invalid) {
            throw new IllegalArgumentException("Message body is not valid bounded JSON", invalid);
        }
        if (root == null) throw new IllegalArgumentException("JSON body must not be empty");
        JsonNode current = root;
        for (PathSegment segment : segments) {
            if (current == null) return false;
            current = segment.property() != null
                    ? current.isObject() ? current.get(segment.property()) : null
                    : current.isArray() ? current.get(segment.index()) : null;
            if (current == null) return false;
        }
        if (kind == ConditionExpressionKind.BODY_JSON_PATH_EXISTS) return true;
        if (kind.isBodyJsonStringPredicate()) {
            if (!current.isTextual()) return false;
            String actual = current.textValue();
            String expected = expectedValue.textValue();
            return switch (kind) {
                case BODY_JSON_PATH_STRING_CONTAINS -> actual.contains(expected);
                case BODY_JSON_PATH_STRING_STARTS_WITH -> actual.startsWith(expected);
                case BODY_JSON_PATH_STRING_ENDS_WITH -> actual.endsWith(expected);
                default -> false;
            };
        }
        if (kind.isBodyJsonNumericPredicate()) {
            if (!current.isNumber()) return false;
            BigDecimal actual = boundedDecimal(current);
            if (kind == ConditionExpressionKind.BODY_JSON_PATH_NUMBER_BETWEEN) {
                return actual.compareTo(boundedDecimal(expectedValue.get(0))) >= 0
                        && actual.compareTo(boundedDecimal(expectedValue.get(1))) <= 0;
            }
            int comparison = actual.compareTo(boundedDecimal(expectedValue));
            return kind == ConditionExpressionKind.BODY_JSON_PATH_NUMBER_GREATER_THAN
                    ? comparison > 0 : comparison < 0;
        }
        return current.equals(expectedValue);
    }

    private static BigDecimal boundedDecimal(JsonNode value) {
        BigDecimal decimal = value.decimalValue();
        if (decimal.precision() > 128 || Math.abs((long) decimal.scale()) > 128) {
            throw new IllegalArgumentException("JSON numeric precision and absolute scale are limited to 128");
        }
        return decimal;
    }

    private static List<PathSegment> parsePath(String path) {
        if (path == null || path.length() > 1024 || !path.startsWith("$")) {
            throw new IllegalArgumentException("JSON path must start with '$' and be at most 1024 characters");
        }
        Matcher matcher = SEGMENT.matcher(path);
        List<PathSegment> segments = new ArrayList<>();
        int offset = 1;
        while (offset < path.length()) {
            if (!matcher.find(offset) || matcher.start() != offset) {
                throw new IllegalArgumentException("JSON path contains an unsupported segment");
            }
            String token = matcher.group();
            if (token.charAt(0) == '.') {
                segments.add(new PathSegment(token.substring(1), -1));
            } else {
                segments.add(new PathSegment(null, Integer.parseInt(token.substring(1, token.length() - 1))));
            }
            if (segments.size() > 16) throw new IllegalArgumentException("JSON path exceeds 16 segments");
            offset = matcher.end();
        }
        if (offset != path.length() || segments.isEmpty()) {
            throw new IllegalArgumentException("JSON path must address at least one property or array index");
        }
        return List.copyOf(segments);
    }

    private record PathSegment(String property, int index) { }
}
