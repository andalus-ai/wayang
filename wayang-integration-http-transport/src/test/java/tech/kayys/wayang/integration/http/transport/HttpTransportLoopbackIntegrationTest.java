package tech.kayys.wayang.integration.http.transport;

import static org.junit.jupiter.api.Assertions.*;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import tech.kayys.wayang.integration.egress.ValidatedDestination;
import tech.kayys.wayang.integration.egress.ValidatedDestinationFixture;
import tech.kayys.wayang.integration.ir.HttpMethod;

/**
 * Exercises the real JDK TCP socket path exclusively against loopback listeners.
 * No external network or DNS lookup is involved.
 */
class HttpTransportLoopbackIntegrationTest {

    @Test
    void performsHttpExchangeOverRealLoopbackSocket() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
             ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<String> request = executor.submit(() -> {
                try (Socket accepted = server.accept()) {
                    String wire = readHeaders(accepted);
                    accepted.getOutputStream().write((
                            "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: 7\r\n\r\nwayang!").getBytes(StandardCharsets.US_ASCII));
                    accepted.getOutputStream().flush();
                    return wire;
                }
            });

            InetAddress loopback = InetAddress.getLoopbackAddress();
            ValidatedDestination destination = destination(server.getLocalPort(), loopback);
            Http11Response response;
            try (PinnedConnection connection = new PinnedSocketConnector().connect(
                    destination, Duration.ofSeconds(2), Duration.ofSeconds(2))) {
                response = new Http11Codec().execute(connection,
                        new Http11Request(HttpMethod.GET, "/health", java.util.Map.of(), new byte[0]), 128, 128);
            }

            assertEquals(200, response.statusCode());
            assertEquals("wayang!", new String(response.body(), StandardCharsets.US_ASCII));
            String requestWire = request.get(2, TimeUnit.SECONDS);
            assertTrue(requestWire.startsWith("GET /health HTTP/1.1\r\n"));
            assertTrue(requestWire.contains("Host: localhost:" + server.getLocalPort() + "\r\n"));
            assertTrue(requestWire.contains("Connection: close\r\n"));
        }
    }

    @Test
    void enforcesReadTimeoutAndClosesRealSocketWhenPeerStalls() throws Exception {
        CountDownLatch requestReceived = new CountDownLatch(1);
        CountDownLatch allowServerToFinish = new CountDownLatch(1);
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
             ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<?> peer = executor.submit(() -> {
                try (Socket accepted = server.accept()) {
                    readHeaders(accepted);
                    requestReceived.countDown();
                    allowServerToFinish.await(2, TimeUnit.SECONDS);
                } catch (Exception ignored) {
                    // Client timeout/close is the expected termination path.
                }
                return null;
            });

            InetAddress loopback = InetAddress.getLoopbackAddress();
            PinnedConnection connection = new PinnedSocketConnector().connect(
                    destination(server.getLocalPort(), loopback), Duration.ofSeconds(2), Duration.ofMillis(150));
            assertThrows(SocketTimeoutException.class, () -> new Http11Codec().execute(connection,
                    new Http11Request(HttpMethod.GET, "/slow", java.util.Map.of(), new byte[0]), 128, 128));
            assertTrue(requestReceived.await(1, TimeUnit.SECONDS));
            assertTrue(connection.socket().isClosed(), "codec must close the socket after a read timeout");
            allowServerToFinish.countDown();
            peer.get(2, TimeUnit.SECONDS);
        } finally {
            allowServerToFinish.countDown();
        }
    }

    private static ValidatedDestination destination(int port, InetAddress address) {
        return ValidatedDestinationFixture.create("http", "localhost", port,
                List.of(address), Instant.now().plusSeconds(30));
    }

    private static String readHeaders(Socket socket) throws IOException {
        BufferedInputStream input = new BufferedInputStream(socket.getInputStream());
        StringBuilder request = new StringBuilder();
        int previous = -1;
        int matched = 0;
        while (request.length() < 16_384) {
            int current = input.read();
            if (current < 0) throw new IOException("client closed before request headers completed");
            request.append((char) current);
            if ((previous == '\r' && current == '\n')) {
                matched++;
                if (matched == 2) return request.toString();
            } else if (current != '\r' && current != '\n') {
                matched = 0;
            } else if (current == '\r') {
                // Preserve the possibility of the CRLFCRLF terminator.
            }
            previous = current;
        }
        throw new IOException("request headers exceeded test bound");
    }
}
