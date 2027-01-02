package tech.kayys.wayang.integration.ir;

import java.util.Objects;

/**
 * Engine-neutral, bounded Split EIP configuration.
 *
 * <p>Expressions are deliberately constrained to body, header, and tokenization forms;
 * this type never carries Camel expression text or endpoint URIs.</p>
 */
public record SplitOptions(
        ExpressionKind expressionKind,
        String expressionValue,
        String delimiter,
        boolean streaming,
        boolean parallelProcessing,
        int maxParts) {

    public enum ExpressionKind { BODY, HEADER, TOKENIZE }

    public SplitOptions {
        Objects.requireNonNull(expressionKind, "expressionKind");
        switch (expressionKind) {
            case BODY -> {
                if (expressionValue != null || delimiter != null) {
                    throw new IllegalArgumentException("BODY does not accept expressionValue or delimiter");
                }
            }
            case HEADER -> {
                requireText(expressionValue, "expressionValue");
                if (delimiter != null) throw new IllegalArgumentException("HEADER does not accept delimiter");
            }
            case TOKENIZE -> {
                if (expressionValue != null) throw new IllegalArgumentException("TOKENIZE does not accept expressionValue");
                if (delimiter == null || delimiter.isEmpty()) {
                    throw new IllegalArgumentException("TOKENIZE requires a non-empty delimiter");
                }
                if (delimiter.length() > 32) {
                    throw new IllegalArgumentException("delimiter must not exceed 32 characters");
                }
            }
        }
        if (maxParts < 1 || maxParts > 100_000) {
            throw new IllegalArgumentException("maxParts must be between 1 and 100000");
        }
    }

    private static void requireText(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank() || value.length() > 256) {
            throw new IllegalArgumentException(field + " must be non-blank and at most 256 characters");
        }
    }
}
