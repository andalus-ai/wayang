package tech.kayys.wayang.integration.camel;

import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import tech.kayys.wayang.integration.ir.SplitOptions;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * Converts the allowlisted, engine-neutral split expression into a bounded Camel expression.
 *
 * <p>Collection and array bodies are traversed lazily. The iterator detects an over-limit
 * payload before yielding the extra item, so a route cannot silently process a truncated split.</p>
 */
final class BoundedSplitExpression implements Expression {
    private final SplitOptions options;

    BoundedSplitExpression(SplitOptions options) {
        this.options = Objects.requireNonNull(options, "options");
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T evaluate(Exchange exchange, Class<T> type) {
        Objects.requireNonNull(exchange, "exchange");
        Object value = switch (options.expressionKind()) {
            case BODY -> exchange.getMessage().getBody();
            case HEADER -> exchange.getMessage().getHeader(options.expressionValue());
            case TOKENIZE -> exchange.getMessage().getBody(String.class);
        };
        if (options.expressionKind() == SplitOptions.ExpressionKind.TOKENIZE) {
            if (!(value instanceof String text)) {
                throw new IllegalArgumentException("TOKENIZE split requires a String body");
            }
            value = tokenize(text, options.delimiter(), options.maxParts());
        }
        Iterable<?> parts = iterable(value);
        Iterable<?> bounded = () -> new BoundedIterator(parts.iterator(), options.maxParts());
        if (type == null || type.isInstance(bounded) || type == Object.class) {
            return (T) bounded;
        }
        throw new IllegalArgumentException("Camel requested an unsupported split expression type: " + type.getName());
    }

    private static Iterable<?> iterable(Object value) {
        if (value == null) {
            throw new IllegalArgumentException("Split expression evaluated to null");
        }
        if (value instanceof Iterable<?> iterable) {
            return iterable;
        }
        if (value instanceof Map<?, ?> map) {
            return map.entrySet();
        }
        if (value instanceof Iterator<?> iterator) {
            return () -> new Iterator<Object>() {
                @Override public boolean hasNext() { return iterator.hasNext(); }
                @Override public Object next() { return iterator.next(); }
            };
        }
        if (value.getClass().isArray()) {
            return () -> new Iterator<>() {
                private final int length = Array.getLength(value);
                private int index;

                @Override public boolean hasNext() { return index < length; }
                @Override public Object next() {
                    if (!hasNext()) throw new NoSuchElementException();
                    return Array.get(value, index++);
                }
            };
        }
        throw new IllegalArgumentException("BODY/HEADER split requires an Iterable, Iterator, Map, or array");
    }

    private static List<String> tokenize(String text, String delimiter, int maxParts) {
        List<String> result = new ArrayList<>(Math.min(maxParts, 256));
        int from = 0;
        int next;
        while ((next = text.indexOf(delimiter, from)) >= 0) {
            if (result.size() == maxParts) {
                throw new IllegalArgumentException("Split payload exceeds configured maxParts=" + maxParts);
            }
            result.add(text.substring(from, next));
            from = next + delimiter.length();
        }
        if (result.size() == maxParts) {
            throw new IllegalArgumentException("Split payload exceeds configured maxParts=" + maxParts);
        }
        result.add(text.substring(from));
        return List.copyOf(result);
    }

    private static final class BoundedIterator implements Iterator<Object> {
        private final Iterator<?> delegate;
        private final int maxParts;
        private int emitted;

        private BoundedIterator(Iterator<?> delegate, int maxParts) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
            this.maxParts = maxParts;
        }

        @Override
        public boolean hasNext() {
            boolean more = delegate.hasNext();
            if (more && emitted == maxParts) {
                throw new IllegalArgumentException("Split payload exceeds configured maxParts=" + maxParts);
            }
            return more;
        }

        @Override
        public Object next() {
            if (!hasNext()) throw new NoSuchElementException();
            emitted++;
            return delegate.next();
        }
    }
}
