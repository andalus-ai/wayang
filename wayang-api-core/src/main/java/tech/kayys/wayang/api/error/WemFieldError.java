package tech.kayys.wayang.api.error;

import java.util.Objects;

/** Bounded, transport-neutral field diagnostic. Message keys are preferred to server prose. */
public record WemFieldError(String field, WemErrorCode code, String messageKey) {
    public WemFieldError {
        field = bounded(field, "field", 256);
        Objects.requireNonNull(code, "code");
        messageKey = bounded(messageKey, "messageKey", 160);
    }

    private static String bounded(String value, String name, int maxLength) {
        Objects.requireNonNull(value, name);
        if (value.isBlank() || value.length() > maxLength || containsControl(value)) {
            throw new IllegalArgumentException(name + " must be non-blank, control-free and at most "
                    + maxLength + " characters");
        }
        return value;
    }

    private static boolean containsControl(String value) {
        return value.chars().anyMatch(Character::isISOControl);
    }
}
