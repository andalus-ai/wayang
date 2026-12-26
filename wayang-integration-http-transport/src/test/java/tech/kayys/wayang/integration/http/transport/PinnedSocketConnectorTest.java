package tech.kayys.wayang.integration.http.transport;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import javax.net.SocketFactory;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.Test;
import tech.kayys.wayang.integration.egress.ValidatedDestination;
import tech.kayys.wayang.integration.egress.ValidatedDestinationFixture;

class PinnedSocketConnectorTest {
    private static final Instant NOW = Instant.parse("2026-12-25T00:00:00Z");

    @Test
    void connectsOnlyToResolvedNumericAddressAndRetainsApprovedHostname() throws Exception {
        var socket = new RecordingSocket();
        var factory = new RecordingSocketFactory(socket);
        var connector = new PinnedSocketConnector(factory, SSLContext.getDefault().getSocketFactory(),
                Clock.fixed(NOW, ZoneOffset.UTC));
        ValidatedDestination destination = destination("http", List.of(ip("8.8.8.8")), NOW.plusSeconds(30));

        try (PinnedConnection connection = connector.connect(destination, Duration.ofSeconds(2), Duration.ofSeconds(5))) {
            assertEquals(new InetSocketAddress(ip("8.8.8.8"), 80), socket.connectedTo);
            assertEquals("api.example.com", connection.hostname());
            assertEquals(socket.connectedTo, connection.remoteAddress());
            assertTrue(socket.connectedTo instanceof InetSocketAddress, "connect target must be an IP socket address");
            assertTrue(((InetSocketAddress) socket.connectedTo).getAddress() != null,
                    "connect target must already be resolved");
        }
        assertTrue(socket.closed);
    }

    @Test
    void triesOnlyTheValidatedAddressSetAndClosesFailedAttempt() throws Exception {
        var first = new RecordingSocket();
        first.failConnect = true;
        var second = new RecordingSocket();
        var factory = new RecordingSocketFactory(first, second);
        var connector = new PinnedSocketConnector(factory, SSLContext.getDefault().getSocketFactory(),
                Clock.fixed(NOW, ZoneOffset.UTC));
        var destination = destination("http", List.of(ip("8.8.8.8"), ip("1.1.1.1")), NOW.plusSeconds(30));

        try (PinnedConnection connection = connector.connect(destination, Duration.ofSeconds(1), Duration.ofSeconds(2))) {
            assertEquals(new InetSocketAddress(ip("1.1.1.1"), 80), connection.remoteAddress());
        }
        assertTrue(first.closed);
        assertEquals(2, factory.created.size());
    }

    @Test
    void rejectsExpiredDestinationBeforeCreatingSocket() throws Exception {
        var factory = new RecordingSocketFactory(new RecordingSocket());
        var connector = new PinnedSocketConnector(factory, SSLContext.getDefault().getSocketFactory(),
                Clock.fixed(NOW, ZoneOffset.UTC));
        var destination = destination("http", List.of(ip("8.8.8.8")), NOW);

        assertThrows(IOException.class,
                () -> connector.connect(destination, Duration.ofSeconds(1), Duration.ofSeconds(1)));
        assertTrue(factory.created.isEmpty());
    }

    @Test
    void enforcesTimeoutBounds() throws Exception {
        var connector = new PinnedSocketConnector(new RecordingSocketFactory(new RecordingSocket()),
                SSLContext.getDefault().getSocketFactory(), Clock.fixed(NOW, ZoneOffset.UTC));
        var destination = destination("http", List.of(ip("8.8.8.8")), NOW.plusSeconds(30));

        assertThrows(IllegalArgumentException.class,
                () -> connector.connect(destination, Duration.ZERO, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class,
                () -> connector.connect(destination, Duration.ofSeconds(1), Duration.ofMinutes(6)));
    }

    private static ValidatedDestination destination(String scheme, List<InetAddress> addresses, Instant expiry) {
        return ValidatedDestinationFixture.create(scheme, "api.example.com", scheme.equals("https") ? 443 : 80,
                addresses, expiry);
    }

    private static InetAddress ip(String value) throws Exception { return InetAddress.getByName(value); }

    private static final class RecordingSocketFactory extends SocketFactory {
        private final List<RecordingSocket> available;
        private final List<RecordingSocket> created = new ArrayList<>();
        private int index;

        private RecordingSocketFactory(RecordingSocket... sockets) { available = List.of(sockets); }
        @Override public Socket createSocket() throws IOException {
            if (index >= available.size()) throw new IOException("no test socket available");
            RecordingSocket socket = available.get(index++);
            created.add(socket);
            return socket;
        }
        @Override public Socket createSocket(String host, int port) { throw new UnsupportedOperationException(); }
        @Override public Socket createSocket(String host, int port, InetAddress local, int localPort) { throw new UnsupportedOperationException(); }
        @Override public Socket createSocket(InetAddress host, int port) { throw new UnsupportedOperationException(); }
        @Override public Socket createSocket(InetAddress host, int port, InetAddress local, int localPort) { throw new UnsupportedOperationException(); }
    }

    private static final class RecordingSocket extends Socket {
        private SocketAddress connectedTo;
        private boolean closed;
        private boolean failConnect;

        @Override public void connect(SocketAddress endpoint, int timeout) throws IOException {
            connectedTo = endpoint;
            if (failConnect) throw new IOException("simulated connect failure");
        }
        @Override public synchronized void close() { closed = true; }
    }
}