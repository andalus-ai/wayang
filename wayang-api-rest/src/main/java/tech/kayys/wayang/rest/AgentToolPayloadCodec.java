package tech.kayys.wayang.rest;

import java.util.Map;

/** JSON boundary used by the trusted REST host when translating model arguments to connector payloads. */
public interface AgentToolPayloadCodec {
    Map<String, Object> decodeObject(byte[] json);
    byte[] encode(Object value);
    String encodeSchema(Map<String, Object> schema);
}
