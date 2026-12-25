package tech.kayys.wayang.integration.http.transport;

import java.io.IOException;

/** Signals malformed, unsupported, or policy-violating HTTP/1.1 wire data. */
public final class Http11ProtocolException extends IOException {
    public Http11ProtocolException(String message) { super(message); }
    public Http11ProtocolException(String message, Throwable cause) { super(message, cause); }
}