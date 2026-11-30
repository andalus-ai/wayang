package tech.kayys.wayang.embed;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Checks the arguments a model supplied for a tool against the tool's declared {@code parameters} schema (a small JSON Schema
 * subset: {@code properties}, {@code required}, {@code type}, {@code enum}, {@code maxLength}, {@code minimum}, {@code maximum}).
 * When {@code properties} is declared, undeclared arguments are refused unless {@code additionalProperties} is {@code true}: the
 * schema is the author's allow-list, not a hint. Problems name the argument, never its value.
 */
final class ToolArgs {
    private ToolArgs() {}

    /** @return the first problem, or empty when the arguments are acceptable (also when no schema was declared) */
    static Optional<String> check(Object schema, Map<String, Object> args) {
        if (!(schema instanceof Map<?, ?> s) || !(s.get("properties") instanceof Map<?, ?> props)) {
            return Optional.empty();
        }
        boolean open = Boolean.TRUE.equals(s.get("additionalProperties"));
        for (String name : args.keySet()) {
            if (!props.containsKey(name) && !open) {
                return Optional.of("the argument '" + name + "' is not one this tool accepts");
            }
        }
        if (s.get("required") instanceof List<?> req) {
            for (Object r : req) {
                if (r instanceof String n && !args.containsKey(n)) return Optional.of("the argument '" + n + "' is required");
            }
        }
        for (Map.Entry<String, Object> e : args.entrySet()) {
            if (props.get(e.getKey()) instanceof Map<?, ?> p) {
                Optional<String> bad = checkValue(e.getKey(), p, e.getValue());
                if (bad.isPresent()) return bad;
            }
        }
        return Optional.empty();
    }

    private static Optional<String> checkValue(String name, Map<?, ?> p, Object v) {
        if (p.get("type") instanceof String type && !typeOk(type, v)) {
            return Optional.of("the argument '" + name + "' must be of type " + type);
        }
        if (p.get("enum") instanceof List<?> allowed && !allowed.contains(v)) {
            return Optional.of("the argument '" + name + "' is not one of the allowed values");
        }
        if (v instanceof String str && p.get("maxLength") instanceof Number max && str.length() > max.intValue()) {
            return Optional.of("the argument '" + name + "' is longer than " + max.intValue() + " characters");
        }
        if (v instanceof Number n) {
            if (p.get("minimum") instanceof Number min && n.doubleValue() < min.doubleValue()) {
                return Optional.of("the argument '" + name + "' is below the minimum");
            }
            if (p.get("maximum") instanceof Number max && n.doubleValue() > max.doubleValue()) {
                return Optional.of("the argument '" + name + "' is above the maximum");
            }
        }
        return Optional.empty();
    }

    private static boolean typeOk(String type, Object v) {
        return switch (type) {
            case "string" -> v instanceof String;
            case "boolean" -> v instanceof Boolean;
            case "integer" -> v instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue());
            case "number" -> v instanceof Number;
            case "array" -> v instanceof List;
            case "object" -> v instanceof Map;
            case "null" -> v == null;
            default -> true; // an unknown type keyword is not enforced
        };
    }
}
