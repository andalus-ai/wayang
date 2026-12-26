package tech.kayys.wayang.integration.camel;

import org.apache.camel.Exchange;
import org.apache.camel.Predicate;

import java.util.Map;
import java.util.Objects;

/**
 * Evaluates HEADER_EQUALS without Camel expression languages or value coercion.
 * Header-name lookup is case-insensitive; ambiguous duplicate case variants fail closed.
 */
final class HeaderEqualsPredicate implements Predicate {
    private final String headerName;
    private final String expectedValue;

    HeaderEqualsPredicate(String headerName, String expectedValue) {
        this.headerName = Objects.requireNonNull(headerName, "headerName");
        this.expectedValue = Objects.requireNonNull(expectedValue, "expectedValue");
    }

    @Override
    public boolean matches(Exchange exchange) {
        if (exchange == null || exchange.getMessage() == null) {
            return false;
        }
        Map<String, Object> headers = exchange.getMessage().getHeaders();
        Object matchedValue = null;
        boolean found = false;
        for (Map.Entry<String, Object> entry : headers.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(headerName)) {
                if (found) {
                    return false;
                }
                found = true;
                matchedValue = entry.getValue();
            }
        }
        return found && matchedValue instanceof String value && expectedValue.equals(value);
    }
}
