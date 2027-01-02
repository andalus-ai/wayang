package tech.kayys.wayang.rest;

import java.io.IOException;
import java.util.Map;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Objects;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Jackson implementation kept in the REST host; the integration SPI remains codec-neutral. */
public final class JacksonAgentToolPayloadCodec implements AgentToolPayloadCodec {
    private static final TypeReference<Map<String, Object>> OBJECT = new TypeReference<>() { };
    private final ObjectMapper mapper;

    public JacksonAgentToolPayloadCodec(ObjectMapper mapper) {
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    @Override
    public Map<String, Object> decodeObject(byte[] json) {
        Objects.requireNonNull(json, "json");
        try {
            return Collections.unmodifiableMap(new LinkedHashMap<>(mapper.readValue(json, OBJECT)));
        } catch (IOException failure) {
            throw new IllegalArgumentException("Agent tool arguments must be a valid JSON object", failure);
        }
    }

    @Override
    public byte[] encode(Object value) {
        try {
            return mapper.writeValueAsBytes(value);
        } catch (JsonProcessingException failure) {
            throw new IllegalArgumentException("Agent tool payload cannot be serialized as JSON", failure);
        }
    }

    @Override
    public String encodeSchema(Map<String, Object> schema) {
        try {
            return mapper.writeValueAsString(schema);
        } catch (JsonProcessingException failure) {
            throw new IllegalArgumentException("Agent tool schema cannot be serialized as JSON", failure);
        }
    }
}
