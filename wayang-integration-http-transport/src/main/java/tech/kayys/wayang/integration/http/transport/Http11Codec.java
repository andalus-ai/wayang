package tech.kayys.wayang.integration.http.transport;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import tech.kayys.wayang.integration.ir.HttpMethod;
import tech.kayys.wayang.integration.ir.HttpEndpointConfiguration;

/**
 * Single-exchange HTTP/1.1 codec. It always sends Connection: close, rejects redirects and
 * unsupported framing, and closes the pinned connection after the exchange.
 */
public final class Http11Codec {
    static final Set<String> ALLOWED_REQUEST_HEADERS = Set.of("accept", "content-type", "x-correlation-id");
    private static final int MAX_STATUS_LINE_BYTES = 8_192;
    private static final int MAX_HEADER_LINE_BYTES = 8_192;
    private static final int MAX_HEADER_BYTES = 65_536;
    private static final int MAX_HEADER_COUNT = 100;
    private static final int MAX_CHUNK_LINE_BYTES = 1_024;

    public Http11Response execute(PinnedConnection connection, HttpEndpointConfiguration configuration,
                                  Map<String, String> headers, byte[] body) throws IOException {
        if (connection == null) throw new NullPointerException("connection");
        try (connection) {
            if (configuration == null) throw new NullPointerException("configuration");
            String target = "/" + configuration.relativePath();
            Http11Request request = new Http11Request(configuration.method(), target, headers, body);
            return executeOpenConnection(connection, request, configuration.maxRequestBytes(), configuration.maxResponseBytes());
        }
    }

    public Http11Response execute(PinnedConnection connection, Http11Request request,
                                  long maxRequestBytes, long maxResponseBytes) throws IOException {
        if (connection == null) throw new NullPointerException("connection");
        try (connection) {
            return executeOpenConnection(connection, request, maxRequestBytes, maxResponseBytes);
        }
    }

    private static Http11Response executeOpenConnection(PinnedConnection connection, Http11Request request,
                                                         long maxRequestBytes, long maxResponseBytes) throws IOException {
        if (request == null) throw new NullPointerException("request");
        requireLimit(maxRequestBytes, "maxRequestBytes");
        requireLimit(maxResponseBytes, "maxResponseBytes");
        byte[] body = request.body();
        if (body.length > maxRequestBytes) throw new Http11ProtocolException("request body exceeds configured limit");
        OutputStream output = connection.socket().getOutputStream();
        InputStream input = connection.socket().getInputStream();
        writeRequest(output, connection.hostname(), connection.remoteAddress().getPort(), request, body);
        output.flush();
        Http11Response response = readResponse(input, request.method(), maxResponseBytes);
        if (response.statusCode() >= 300 && response.statusCode() < 400) {
            throw new Http11ProtocolException("redirect responses are denied");
        }
        return response;
    }

    private static void writeRequest(OutputStream output, String hostname, int port, Http11Request request, byte[] body)
            throws IOException {
        StringBuilder wire = new StringBuilder()
                .append(request.method().name()).append(' ').append(request.originFormTarget()).append(" HTTP/1.1\r\n")
                .append("Host: ").append(hostname).append(':').append(port).append("\r\n")
                .append("Connection: close\r\n")
                .append("Content-Length: ").append(body.length).append("\r\n");
        request.headers().forEach((name, value) -> wire.append(name).append(": ").append(value).append("\r\n"));
        wire.append("\r\n");
        output.write(wire.toString().getBytes(StandardCharsets.US_ASCII));
        output.write(body);
    }
    private static Http11Response readResponse(InputStream input, HttpMethod method, long maxBody) throws IOException {
        String status = readLine(input, MAX_STATUS_LINE_BYTES);
        if (status == null || !status.matches("HTTP/1\\.[01] [1-5][0-9]{2}(?: [\\x20-\\x7e]*)?")) {
            throw new Http11ProtocolException("invalid HTTP status line");
        }
        int code = Integer.parseInt(status.substring(9, 12));
        String reason = status.length() > 13 ? status.substring(13) : "";
        Map<String, List<String>> headers = readHeaders(input);
        if (headers.containsKey("transfer-encoding") && headers.containsKey("content-length")) {
            throw new Http11ProtocolException("ambiguous response framing is denied");
        }
        byte[] body;
        if (code < 200) throw new Http11ProtocolException("informational and protocol-upgrade responses are not supported");
        if (method == HttpMethod.HEAD || code == 204 || code == 304) {
            body = new byte[0];
        } else if (headers.containsKey("transfer-encoding")) {
            List<String> encodings = headers.get("transfer-encoding");
            if (encodings.size() != 1 || !encodings.get(0).equalsIgnoreCase("chunked")) {
                throw new Http11ProtocolException("unsupported transfer encoding");
            }
            body = readChunked(input, maxBody);
        } else if (headers.containsKey("content-length")) {
            long length = parseContentLength(headers.get("content-length"));
            if (length > maxBody) throw new Http11ProtocolException("response exceeds configured limit");
            body = readExactly(input, length);
        } else {
            throw new Http11ProtocolException("close-delimited response bodies are not supported");
        }
        return new Http11Response(code, reason, headers, body);
    }

    private static Map<String, List<String>> readHeaders(InputStream input) throws IOException {
        Map<String, List<String>> headers = new LinkedHashMap<>();
        int total = 0;
        while (true) {
            String line = readLine(input, MAX_HEADER_LINE_BYTES);
            if (line == null) throw new EOFException("unexpected EOF in response headers");
            total += line.length() + 2;
            if (total > MAX_HEADER_BYTES) throw new Http11ProtocolException("response headers exceed limit");
            if (line.isEmpty()) return headers;
            if (headers.values().stream().mapToInt(List::size).sum() >= MAX_HEADER_COUNT
                    || line.charAt(0) == ' ' || line.charAt(0) == '\t') {
                throw new Http11ProtocolException("too many headers or obsolete folded header");
            }
            int colon = line.indexOf(':');
            if (colon <= 0) throw new Http11ProtocolException("malformed response header");
            String name = line.substring(0, colon);
            if (!name.matches("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) {
                throw new Http11ProtocolException("invalid response header name");
            }
            String value = line.substring(colon + 1).trim();
            if (value.chars().anyMatch(c -> c < 0x20 && c != '\t' || c == 0x7f)) {
                throw new Http11ProtocolException("invalid response header value");
            }
            headers.computeIfAbsent(name.toLowerCase(Locale.ROOT), ignored -> new ArrayList<>()).add(value);
        }
    }

    private static long parseContentLength(List<String> values) throws IOException {
        if (values.size() != 1) throw new Http11ProtocolException("duplicate Content-Length is denied");
        try {
            if (!values.get(0).matches("[0-9]{1,19}")) throw new NumberFormatException("not decimal digits");
            long value = Long.parseLong(values.get(0));
            if (value < 0) throw new NumberFormatException("negative");
            return value;
        } catch (NumberFormatException exception) {
            throw new Http11ProtocolException("invalid Content-Length", exception);
        }
    }

    private static byte[] readChunked(InputStream input, long maximum) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        while (true) {
            String line = readLine(input, MAX_CHUNK_LINE_BYTES);
            if (line == null) throw new EOFException("unexpected EOF before chunk size");
            String sizeText = line;
            if (!sizeText.matches("[0-9A-Fa-f]{1,15}")) {
                throw new Http11ProtocolException("invalid chunk size or unsupported chunk extension");
            }
            long size;
            try { size = Long.parseLong(sizeText, 16); }
            catch (NumberFormatException exception) { throw new Http11ProtocolException("invalid chunk size", exception); }
            if (size == 0) {
                int trailerBytes = 0;
                int trailerCount = 0;
                while (true) {
                    String trailer = readLine(input, MAX_HEADER_LINE_BYTES);
                    if (trailer == null) throw new EOFException("unexpected EOF in chunk trailers");
                    trailerBytes += trailer.length() + 2;
                    if (trailerBytes > MAX_HEADER_BYTES) throw new Http11ProtocolException("chunk trailers exceed limit");
                    if (trailer.isEmpty()) return body.toByteArray();
                    if (++trailerCount > MAX_HEADER_COUNT || trailer.charAt(0) == ' ' || trailer.charAt(0) == '\\t') {
                        throw new Http11ProtocolException("too many or folded chunk trailers");
                    }
                    int colon = trailer.indexOf(':');
                    if (colon <= 0) throw new Http11ProtocolException("malformed chunk trailer");
                    String name = trailer.substring(0, colon);
                    if (!name.matches("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) {
                        throw new Http11ProtocolException("invalid chunk trailer name");
                    }
                    String lowerName = name.toLowerCase(Locale.ROOT);
                    if (Set.of("content-length", "transfer-encoding", "host", "trailer").contains(lowerName)) {
                        throw new Http11ProtocolException("forbidden framing field in chunk trailer");
                    }
                    String value = trailer.substring(colon + 1);
                    if (value.chars().anyMatch(ch -> ch < 0x20 && ch != '\\t' || ch == 0x7f)) {
                        throw new Http11ProtocolException("invalid chunk trailer value");
                    }
                }
            }
            if (size > maximum - body.size()) throw new Http11ProtocolException("response exceeds configured limit");
            body.write(readExactly(input, size));
            expectCrlf(input);
        }
    }

    private static byte[] readExactly(InputStream input, long length) throws IOException {
        if (length > Integer.MAX_VALUE) throw new Http11ProtocolException("response body exceeds implementation limit");
        byte[] result = new byte[(int) length];
        int offset = 0;
        while (offset < result.length) {
            int count = input.read(result, offset, result.length - offset);
            if (count < 0) throw new EOFException("unexpected EOF in response body");
            offset += count;
        }
        return result;
    }

    private static String readLine(InputStream input, int maximum) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int previous = -1;
        while (line.size() <= maximum) {
            int next = input.read();
            if (next < 0) return line.size() == 0 ? null : throwEofLine();
            if (previous == '\r' && next == '\n') {
                byte[] bytes = line.toByteArray();
                return new String(bytes, 0, bytes.length - 1, StandardCharsets.US_ASCII);
            }
            if (next > 0x7e || (next < 0x20 && next != '\r' && next != '\t')) {
                throw new Http11ProtocolException("non-ASCII or control byte in HTTP line");
            }
            if (previous == '\r') throw new Http11ProtocolException("bare CR in HTTP line");
            if (next == '\n') throw new Http11ProtocolException("bare LF in HTTP line");
            line.write(next);
            previous = next;
        }
        throw new Http11ProtocolException("HTTP line exceeds limit");
    }

    private static String throwEofLine() throws EOFException { throw new EOFException("truncated HTTP line"); }

    private static void expectCrlf(InputStream input) throws IOException {
        if (input.read() != '\r' || input.read() != '\n') throw new Http11ProtocolException("chunk missing CRLF");
    }

    private static void requireLimit(long value, String name) {
        if (value < 1 || value > 10_485_760L) throw new IllegalArgumentException(name + " is outside supported bounds");
    }
}