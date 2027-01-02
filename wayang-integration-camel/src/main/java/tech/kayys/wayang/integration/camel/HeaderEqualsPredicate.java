package tech.kayys.wayang.integration.camel;

import org.apache.camel.Exchange;
import org.apache.camel.Predicate;
import tech.kayys.wayang.integration.ir.ConditionExpressionKind;

import java.util.Map;
import java.util.Objects;

/**
 * Evaluates the closed Integration IR header predicate set without Camel expression languages,
 * type coercion, or implicit case folding of values. Header names are case-insensitive;
 * duplicate case variants fail closed.
 */
final class HeaderEqualsPredicate implements Predicate {
    private final ConditionExpressionKind kind;
    private final String headerName;
    private final String expectedValue;

    HeaderEqualsPredicate(String headerName, String expectedValue) {
        this(ConditionExpressionKind.HEADER_EQUALS, headerName, expectedValue);
    }

    HeaderEqualsPredicate(ConditionExpressionKind kind, String headerName, String expectedValue) {
        this.kind = Objects.requireNonNull(kind, "kind");
        if (!kind.isHeaderPredicate()) {
            throw new IllegalArgumentException("HeaderEqualsPredicate requires a header predicate kind");
        }
        this.headerName = Objects.requireNonNull(headerName, "headerName");
        this.expectedValue = Objects.requireNonNull(expectedValue, "expectedValue");
    }

    @Override
    public boolean matches(Exchange exchange) {
        if (exchange == null || exchange.getMessage() == null) return false;
        Map<String, Object> headers = exchange.getMessage().getHeaders();
        Object matchedValue = null;
        boolean found = false;
        for (Map.Entry<String, Object> entry : headers.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(headerName)) {
                if (found) return false;
                found = true;
                matchedValue = entry.getValue();
            }
        }
        if (kind == ConditionExpressionKind.HEADER_EXISTS) return found;
        if (!found || !(matchedValue instanceof String value)) return false;
        return switch (kind) {
            case HEADER_EQUALS -> expectedValue.equals(value);
            case HEADER_NOT_EQUALS -> !expectedValue.equals(value);
            case HEADER_CONTAINS -> value.contains(expectedValue);
            case HEADER_STARTS_WITH -> value.startsWith(expectedValue);
            case HEADER_EXISTS -> true;
            default -> false;
        };
    }
}
