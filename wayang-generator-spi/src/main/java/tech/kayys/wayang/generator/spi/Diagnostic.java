package tech.kayys.wayang.generator.spi;

import java.util.Objects;

/** Bounded, structured diagnostic. Do not place secrets or complete source payloads in messages. */
public record Diagnostic(Severity severity, String code, String message, String location) {
    public Diagnostic {
        Objects.requireNonNull(severity, "severity");
        requireText(code, "code");
        requireText(message, "message");
        location = location == null ? "" : location;
        if (code.length() > 128 || message.length() > 2_000 || location.length() > 512) {
            throw new IllegalArgumentException("Diagnostic fields exceed their maximum length");
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }

    public enum Severity { INFO, WARNING, ERROR }
}
