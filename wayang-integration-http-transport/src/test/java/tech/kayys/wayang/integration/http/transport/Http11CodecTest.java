package tech.kayys.wayang.integration.http.transport;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import tech.kayys.wayang.integration.egress.ValidatedDestinationFixture;
import tech.kayys.wayang.integration.ir.HttpMethod;
import tech.kayys.wayang.integration.ir.HttpEndpointConfiguration;
import tech.kayys.wayang.integration.ir.HttpRedirectPolicy;

class Http11CodecTest {
    @Test
    void writesSafeRequestAndReadsContentLengthResponse() throws Exception {
        var socket = new ScriptedSocket("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: 5\r\n\r\nhello");
        var response = new Http11Codec().execute(connection(socket),
                new Http11Request(HttpMethod.POST, "/v1/items", Map.of("content-type", "application/json"), "{}".getBytes(StandardCharsets.UTF_8)),
                32, 32);

        assertEquals(200, response.statusCode());
        assertEquals("hello", new String(response.body(), StandardCharsets.UTF_8));
        String wire = socket.output.toString(StandardCharsets.US_ASCII);
        assertTrue(wire.startsWith("POST /v1/items HTTP/1.1\r\n"));
        assertTrue(wire.contains("Host: api.example.com:80\r\n"));
        assertTrue(wire.contains("Connection: close\r\n"));
        assertTrue(wire.contains("Content-Length: 2\r\n"));
        assertTrue(socket.closed);
    }

    @Test
    void executesTypedHttpEndpointConfiguration() throws Exception {
        var socket = new ScriptedSocket("HTTP/1.1 204 No Content\r\nContent-Length: 0\r\n\r\n");
        var configuration = new HttpEndpointConfiguration("public-api", HttpMethod.GET, "v1/status",
                1_000, 2_000, 128, 256, HttpRedirectPolicy.DENY);
        var response = new Http11Codec().execute(connection(socket), configuration, Map.of("accept", "application/json"), new byte[0]);
        assertEquals(204, response.statusCode());
        assertTrue(socket.output.toString(StandardCharsets.US_ASCII).startsWith("GET /v1/status HTTP/1.1\r\n"));
    }

    @Test
    void readsBoundedChunkedResponse() throws Exception {
        var socket = new ScriptedSocket("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n"
                + "3\r\nabc\r\n2\r\nde\r\n0\r\n\r\n");
        var response = new Http11Codec().execute(connection(socket),
                new Http11Request(HttpMethod.GET, "/health", Map.of(), new byte[0]), 10, 5);
        assertEquals("abcde", new String(response.body(), StandardCharsets.US_ASCII));
    }

    @Test
    void rejectsResponseLargerThanConfiguredLimit() throws Exception {
        var socket = new ScriptedSocket("HTTP/1.1 200 OK\r\nContent-Length: 6\r\n\r\n123456");
        assertThrows(Http11ProtocolException.class, () -> new Http11Codec().execute(connection(socket),
                new Http11Request(HttpMethod.GET, "/health", Map.of(), new byte[0]), 10, 5));
        assertTrue(socket.closed);
    }

    @Test
    void rejectsRedirectsAndClosesConnection() throws Exception {
        var socket = new ScriptedSocket("HTTP/1.1 302 Found\r\nLocation: https://elsewhere.invalid/\r\nContent-Length: 0\r\n\r\n");
        var exception = assertThrows(Http11ProtocolException.class, () -> new Http11Codec().execute(connection(socket),
                new Http11Request(HttpMethod.GET, "/resource", Map.of(), new byte[0]), 10, 10));
        assertTrue(exception.getMessage().contains("redirect"));
        assertTrue(socket.closed);
    }

    @Test
    void rejectsAmbiguousAndUnsupportedResponseFraming() throws Exception {
        var ambiguous = new ScriptedSocket("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nTransfer-Encoding: chunked\r\n\r\n");
        assertThrows(Http11ProtocolException.class, () -> new Http11Codec().execute(connection(ambiguous),
                new Http11Request(HttpMethod.GET, "/", Map.of(), new byte[0]), 10, 10));
        var duplicate = new ScriptedSocket("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nContent-Length: 0\r\n\r\n");
        assertThrows(Http11ProtocolException.class, () -> new Http11Codec().execute(connection(duplicate),
                new Http11Request(HttpMethod.GET, "/", Map.of(), new byte[0]), 10, 10));
        var closeDelimited = new ScriptedSocket("HTTP/1.1 200 OK\r\n\r\n");
        assertThrows(Http11ProtocolException.class, () -> new Http11Codec().execute(connection(closeDelimited),
                new Http11Request(HttpMethod.GET, "/", Map.of(), new byte[0]), 10, 10));
    }

    @Test
    void rejectsMalformedCrlfAndUnsupportedTransferCodings() throws Exception {
        var bareLf = new ScriptedSocket("HTTP/1.1 200 OK\nContent-Length: 0\r\n\r\n");
        assertThrows(Http11ProtocolException.class, () -> new Http11Codec().execute(connection(bareLf),
                new Http11Request(HttpMethod.GET, "/", Map.of(), new byte[0]), 10, 10));
        var unsupported = new ScriptedSocket("HTTP/1.1 200 OK\r\nTransfer-Encoding: gzip\r\n\r\n");
        assertThrows(Http11ProtocolException.class, () -> new Http11Codec().execute(connection(unsupported),
                new Http11Request(HttpMethod.GET, "/", Map.of(), new byte[0]), 10, 10));
        assertTrue(bareLf.closed);
        assertTrue(unsupported.closed);
    }

    @Test
    void rejectsUnsafeHeadersAndRequestTargets() {
        assertThrows(IllegalArgumentException.class,
                () -> new Http11Request(HttpMethod.GET, "/x", Map.of("authorization", "Bearer secret"), new byte[0]));
        assertThrows(IllegalArgumentException.class,
                () -> new Http11Request(HttpMethod.GET, "/x", Map.of("x-correlation-id", "ok\r\nHost: attacker"), new byte[0]));
        assertThrows(IllegalArgumentException.class,
                () -> new Http11Request(HttpMethod.GET, "/../admin", Map.of(), new byte[0]));
        assertThrows(IllegalArgumentException.class,
                () -> new Http11Request(HttpMethod.GET, "/%2e%2e/admin", Map.of(), new byte[0]));
    }

    @Test
    void closesConnectionWhenRequestExceedsConfiguredLimit() throws Exception {
        var socket = new ScriptedSocket("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n");
        assertThrows(Http11ProtocolException.class, () -> new Http11Codec().execute(connection(socket),
                new Http11Request(HttpMethod.POST, "/submit", Map.of(), new byte[6]), 5, 10));
        assertTrue(socket.closed);
        assertEquals(0, socket.output.size());
    }

    @Test
    void rejectsNonDecimalContentLengthAndFramingTrailers() throws Exception {
        var signedLength = new ScriptedSocket("HTTP/1.1 200 OK\r\nContent-Length: +1\r\n\r\nx");
        assertThrows(Http11ProtocolException.class, () -> new Http11Codec().execute(connection(signedLength),
                new Http11Request(HttpMethod.GET, "/", Map.of(), new byte[0]), 10, 10));
        var forbiddenTrailer = new ScriptedSocket("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n0\r\nContent-Length: 0\r\n\r\n");
        assertThrows(Http11ProtocolException.class, () -> new Http11Codec().execute(connection(forbiddenTrailer),
                new Http11Request(HttpMethod.GET, "/", Map.of(), new byte[0]), 10, 10));
    }
    @Test
    void rejectsRequestBodyAboveConfiguredLimit() throws Exception {
        var socket = new ScriptedSocket("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n");
        assertThrows(Http11ProtocolException.class, () -> new Http11Codec().execute(connection(socket),
                new Http11Request(HttpMethod.POST, "/submit", Map.of(), new byte[6]), 5, 10));
        assertTrue(socket.closed);
    }


    @Test
    void closesConnectionAndCancelsWriterWhenWriteDeadlineExpires() throws Exception {
        var socket = new BlockingWriteSocket();
        var codec = new Http11Codec(new Http11WritePolicy(150, 1));
        long started = System.nanoTime();

        assertThrows(SocketTimeoutException.class, () -> codec.execute(connection(socket),
                new Http11Request(HttpMethod.POST, "/submit", Map.of(), new byte[1]), 10, 10));

        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        assertTrue(socket.closed);
        assertTrue(elapsedMillis < 2_000, "write timeout must return within a bounded interval");
    }

    private static PinnedConnection connection(Socket socket) throws Exception {
        var address = new InetSocketAddress(InetAddress.getByName("8.8.8.8"), 80);
        var registry = new ActiveConnectionRegistry();
        long revision = registry.revision("test-tenant", "test-policy");
        var lease = registry.register("test-tenant", "test-policy", revision, socket);
        return new PinnedConnection(socket, address, "api.example.com", lease);
    }


    private static final class BlockingWriteSocket extends Socket {
        private volatile boolean closed;
        private final OutputStream output = new OutputStream() {
            @Override public void write(int value) throws IOException {
                synchronized (BlockingWriteSocket.this) {
                    while (!closed) {
                        try { BlockingWriteSocket.this.wait(); }
                        catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new IOException("writer interrupted", interrupted);
                        }
                    }
                }
                throw new IOException("socket closed during write");
            }
        };
        @Override public OutputStream getOutputStream() { return output; }
        @Override public ByteArrayInputStream getInputStream() { return new ByteArrayInputStream(new byte[0]); }
        @Override public synchronized void close() {
            closed = true;
            notifyAll();
        }
    }

    private static final class ScriptedSocket extends Socket {
        private final ByteArrayInputStream input;
        private final ByteArrayOutputStream output = new ByteArrayOutputStream();
        private boolean closed;
        private ScriptedSocket(String response) { input = new ByteArrayInputStream(response.getBytes(StandardCharsets.US_ASCII)); }
        @Override public ByteArrayInputStream getInputStream() { return input; }
        @Override public ByteArrayOutputStream getOutputStream() { return output; }
        @Override public synchronized void close() throws IOException { closed = true; super.close(); }
    }
}