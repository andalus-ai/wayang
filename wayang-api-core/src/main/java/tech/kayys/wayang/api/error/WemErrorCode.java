package tech.kayys.wayang.api.error;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Immutable, globally stable Wayang error identifier.
 *
 * <p>Allocation and meaning are governed by the canonical WEM registry. This
 * value type validates syntax; it does not allocate or register identifiers.</p>
 */
public record WemErrorCode(String value) {
    private static final Pattern FORMAT = Pattern.compile("WYG-[A-Z]{3,8}-[0-9]{3,6}");

    public WemErrorCode {
        Objects.requireNonNull(value, "value");
        if (!FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid WEM error code: " + value);
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
