package tech.kayys.wayang.embed;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ToolArgsTest {
    private static final Map<String, Object> SCHEMA = Map.of("type", "object", "required", List.of("q"), "properties", Map.of(
            "q", Map.of("type", "string", "maxLength", 5),
            "n", Map.of("type", "integer", "minimum", 1, "maximum", 10),
            "mode", Map.of("type", "string", "enum", List.of("fast", "slow")),
            "tags", Map.of("type", "array")));

    @Test
    void noSchemaOrNoPropertiesAcceptsAnything() {
        assertTrue(ToolArgs.check(null, Map.of("x", 1)).isEmpty());
        assertTrue(ToolArgs.check(Map.of("type", "object"), Map.of("x", 1)).isEmpty());
    }

    @Test
    void validArgumentsPass() {
        assertTrue(ToolArgs.check(SCHEMA, Map.of("q", "hi", "n", 3, "mode", "fast", "tags", List.of())).isEmpty());
    }

    @Test
    void undeclaredArgumentsAreRefusedUnlessTheSchemaIsOpen() {
        var bad = ToolArgs.check(SCHEMA, Map.of("q", "hi", "headers", Map.of("Authorization", "x")));
        assertTrue(bad.isPresent());
        assertTrue(bad.get().contains("'headers'"));
        assertFalse(bad.get().contains("Authorization"), "values are never echoed");
        var open = Map.<String, Object>of("properties", Map.of("q", Map.of("type", "string")), "additionalProperties", true);
        assertTrue(ToolArgs.check(open, Map.of("q", "a", "other", 1)).isEmpty());
    }

    @Test
    void requiredTypesEnumsAndBoundsAreEnforced() {
        assertTrue(ToolArgs.check(SCHEMA, Map.of("n", 2)).orElse("").contains("'q' is required"));
        assertTrue(ToolArgs.check(SCHEMA, Map.of("q", 5)).orElse("").contains("type string"));
        assertTrue(ToolArgs.check(SCHEMA, Map.of("q", "toolong")).orElse("").contains("longer than 5"));
        assertTrue(ToolArgs.check(SCHEMA, Map.of("q", "a", "n", 1.5)).orElse("").contains("type integer"));
        assertTrue(ToolArgs.check(SCHEMA, Map.of("q", "a", "n", 0)).orElse("").contains("below"));
        assertTrue(ToolArgs.check(SCHEMA, Map.of("q", "a", "n", 11)).orElse("").contains("above"));
        assertTrue(ToolArgs.check(SCHEMA, Map.of("q", "a", "mode", "warp")).orElse("").contains("allowed values"));
        assertTrue(ToolArgs.check(SCHEMA, Map.of("q", "a", "tags", "x")).orElse("").contains("type array"));
        assertTrue(ToolArgs.check(SCHEMA, Map.of("q", "a", "n", 4.0)).isEmpty(), "4.0 is an integer value");
    }
}
