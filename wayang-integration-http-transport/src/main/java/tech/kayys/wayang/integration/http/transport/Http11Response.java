package tech.kayys.wayang.integration.http.transport;

import java.util.List;
import java.util.Map;

/** Immutable bounded HTTP response; header names are lowercase and values preserve wire order. */
public record Http11Response(int statusCode, String reasonPhrase, Map<String, List<String>> headers, byte[] body) {
    public Http11Response {
        headers = headers.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                Map.Entry::getKey, e -> List.copyOf(e.getValue())));
        body = body.clone();
    }
    @Override public byte[] body() { return body.clone(); }
}