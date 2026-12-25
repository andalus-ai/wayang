package tech.kayys.wayang.integration.http.transport;

import java.util.Map;
import java.util.Objects;
import tech.kayys.wayang.integration.ir.HttpMethod;

/** Immutable, bounded HTTP/1.1 request input. Authentication and arbitrary headers are intentionally unsupported. */
public record Http11Request(HttpMethod method, String originFormTarget, Map<String, String> headers, byte[] body) {
    public Http11Request {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(originFormTarget, "originFormTarget");
        Objects.requireNonNull(headers, "headers");
        Objects.requireNonNull(body, "body");
        headers = Map.copyOf(headers);
        body = body.clone();
        if (!originFormTarget.startsWith("/") || originFormTarget.startsWith("//")
                || originFormTarget.length() > 2048
                || !originFormTarget.matches("/[A-Za-z0-9._~/%-]*")
                || originFormTarget.contains("//")
                || originFormTarget.matches("(?i).*%(?:2e|2f|5c).*")
                || java.util.Arrays.stream(originFormTarget.split("/", -1))
                    .anyMatch(segment -> segment.equals(".") || segment.equals(".."))) {
            throw new IllegalArgumentException("originFormTarget must be a safe origin-form path");
        }
        for (var entry : headers.entrySet()) {
            String name = entry.getKey();
            String value = entry.getValue();
            if (name == null || value == null || !Http11Codec.ALLOWED_REQUEST_HEADERS.contains(name.toLowerCase(java.util.Locale.ROOT))
                    || !name.equals(name.toLowerCase(java.util.Locale.ROOT))
                    || value.length() > 4096 || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0
                    || value.chars().anyMatch(c -> c < 0x20 && c != '\t' || c == 0x7f)) {
                throw new IllegalArgumentException("request contains an unsupported or unsafe header");
            }
        }
        if (body.length > 10_485_760) throw new IllegalArgumentException("request body exceeds absolute maximum");
    }

    @Override public byte[] body() { return body.clone(); }
}