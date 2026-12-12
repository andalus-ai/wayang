package tech.kayys.wayang.adapter.worker.process;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Collections;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Encodes Wayang values as protocol-v1 typed envelopes and decodes worker outputs. */
final class WorkerProcessValueCodec {
    private static final String SCHEMA_VERSION = "1.0";
    private static final int MAX_DEPTH = 32;

    private WorkerProcessValueCodec() {
    }

    static ObjectNode encode(ObjectMapper mapper, Object value) {
        ObjectNode envelope = mapper.createObjectNode();
        envelope.put("type", typeOf(value));
        envelope.put("schemaVersion", SCHEMA_VERSION);
        envelope.set("value", mapper.valueToTree(jsonValue(value, 0)));
        return envelope;
    }

    static Map<String, Object> decodeOutputs(ObjectMapper mapper, String responseJson) throws IOException {
        JsonNode response = mapper.readTree(responseJson);
        JsonNode outputs = response.path("outputs");
        if (!outputs.isObject()) {
            throw new IOException("Worker success response does not contain an outputs object");
        }
        Map<String, Object> decoded = new LinkedHashMap<>();
        var fields = outputs.fields();
        while (fields.hasNext()) {
            var entry = fields.next();
            JsonNode envelope = entry.getValue();
            if ("payload-ref".equals(envelope.path("type").asText())) {
                throw new IOException("Worker returned a payload reference but no payload broker is configured");
            }
            if (!"1.0".equals(envelope.path("schemaVersion").asText())) {
                throw new IOException("Worker output '" + entry.getKey() + "' uses an unsupported value schema version");
            }
            JsonNode value = envelope.get("value");
            String type = envelope.path("type").asText();
            if (value == null || !matches(type, value)) {
                throw new IOException("Worker output '" + entry.getKey() + "' has a mismatched typed value");
            }
            decoded.put(entry.getKey(), mapper.convertValue(value, Object.class));
        }
        return Collections.unmodifiableMap(decoded);
    }

    private static boolean matches(String type, JsonNode value) {
        return switch (type) {
            case "null" -> value.isNull();
            case "boolean" -> value.isBoolean();
            case "integer" -> value.isIntegralNumber();
            case "number" -> value.isNumber();
            case "string" -> value.isTextual();
            case "array" -> value.isArray();
            case "object" -> value.isObject();
            default -> false;
        };
    }

    private static String typeOf(Object value) {
        if (value == null) return "null";
        if (value instanceof Boolean) return "boolean";
        if (value instanceof Byte || value instanceof Short || value instanceof Integer
                || value instanceof Long || value instanceof BigInteger) return "integer";
        if (value instanceof Number) return "number";
        if (value instanceof CharSequence || value instanceof Character) return "string";
        if (value instanceof List<?>) return "array";
        if (value instanceof Map<?, ?>) return "object";
        throw new IllegalArgumentException("Unsupported worker value type: " + value.getClass().getName());
    }

    private static Object jsonValue(Object value, int depth) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("Worker input value exceeds maximum nesting depth");
        }
        if (value == null || value instanceof Boolean || value instanceof String) return value;
        if (value instanceof Character character) return character.toString();
        if (value instanceof Byte || value instanceof Short || value instanceof Integer
                || value instanceof Long || value instanceof BigInteger) return value;
        if (value instanceof BigDecimal decimal) return decimal;
        if (value instanceof Float number) {
            if (!Float.isFinite(number)) throw new IllegalArgumentException("Non-finite worker input number");
            return number;
        }
        if (value instanceof Double number) {
            if (!Double.isFinite(number)) throw new IllegalArgumentException("Non-finite worker input number");
            return number;
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>();
            map.forEach((key, item) -> {
                if (!(key instanceof String text) || text.isBlank()) {
                    throw new IllegalArgumentException("Worker input object keys must be non-blank strings");
                }
                copy.put(text, jsonValue(item, depth + 1));
            });
            return copy;
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            list.forEach(item -> copy.add(jsonValue(item, depth + 1)));
            return copy;
        }
        throw new IllegalArgumentException("Unsupported worker input value type: " + value.getClass().getName());
    }
}
