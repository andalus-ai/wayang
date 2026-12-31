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
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.SocketFactory;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.Test;
import tech.kayys.wayang.integration.egress.AddressResolution;
import tech.kayys.wayang.integration.egress.DestinationRequest;
import tech.kayys.wayang.integration.egress.EgressPolicy;
import tech.kayys.wayang.integration.egress.EgressPolicyProvider;
import tech.kayys.wayang.integration.egress.PolicyEnforcingDestinationResolver;
import tech.kayys.wayang.integration.egress.ValidatedDestination;
import tech.kayys.wayang.integration.egress.ValidatedDestinationFixture;

class PinnedSocketConnectorTest {
    private static final Instant NOW = Instant.parse("2026-12-25T00:00:00Z");

    @Test
    void connectsOnlyToResolvedNumericAddressAndRetainsApprovedHostname() throws Exception {
        var socket = new RecordingSocket();
        var factory = new RecordingSocketFactory(socket);
        var connector = new PinnedSocketConnector(testPolicyProvider(), factory, SSLContext.getDefault().getSocketFactory(),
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
        var connector = new PinnedSocketConnector(testPolicyProvider(), factory, SSLContext.getDefault().getSocketFactory(),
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
        var connector = new PinnedSocketConnector(testPolicyProvider(), factory, SSLContext.getDefault().getSocketFactory(),
                Clock.fixed(NOW, ZoneOffset.UTC));
        var destination = destination("http", List.of(ip("8.8.8.8")), NOW);

        assertThrows(IOException.class,
                () -> connector.connect(destination, Duration.ofSeconds(1), Duration.ofSeconds(1)));
        assertTrue(factory.created.isEmpty());
    }

    @Test
    void dnsRebindingAfterValidationCannotChangeTheNumericSocketTarget() throws Exception {
        var dnsCalls = new AtomicInteger();
        var firstResolvedAddress = ip("8.8.8.8");
        var reboundAddress = ip("127.0.0.1");
        var policy = new EgressPolicy("tenant-a", "public-api", Set.of("api.example.com"),
                Set.of("http"), Set.of(80), Duration.ofSeconds(30));
        var resolver = new PolicyEnforcingDestinationResolver(
                (tenant, id) -> CompletableFuture.completedFuture(Optional.of(policy)),
                hostname -> {
                    int call = dnsCalls.incrementAndGet();
                    // A hypothetical later lookup now points to loopback. The transport must never ask again.
                    return CompletableFuture.completedFuture(new AddressResolution(
                            List.of(call == 1 ? firstResolvedAddress : reboundAddress), NOW.plusSeconds(30)));
                },
                Clock.fixed(NOW, ZoneOffset.UTC));
        var validated = resolver.resolve(
                new DestinationRequest("tenant-a", "public-api", "http", "api.example.com", 80))
                .toCompletableFuture().join();

        var socket = new RecordingSocket();
        var connector = new PinnedSocketConnector(testPolicyProvider(), new RecordingSocketFactory(socket),
                SSLContext.getDefault().getSocketFactory(), Clock.fixed(NOW, ZoneOffset.UTC));
        try (PinnedConnection connection = connector.connect(
                validated, Duration.ofSeconds(1), Duration.ofSeconds(2))) {
            assertEquals("8.8.8.8", ((InetSocketAddress) connection.remoteAddress())
                    .getAddress().getHostAddress());
            assertEquals("api.example.com", connection.hostname());
        }

        assertEquals(1, dnsCalls.get(), "transport must not resolve the approved hostname a second time");
        assertEquals("8.8.8.8", ((InetSocketAddress) socket.connectedTo).getAddress().getHostAddress());
        assertTrue(socket.closed);
    }

    @Test
    void closesSocketWhenDnsPlanExpiresDuringConnect() throws Exception {
        var instant = new AtomicReference<>(NOW);
        Clock advancingClock = new Clock() {
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) {
                return zone.equals(ZoneOffset.UTC) ? this : Clock.fixed(instant.get(), zone);
            }
            @Override public Instant instant() { return instant.get(); }
        };
        var socket = new RecordingSocket();
        socket.afterConnect = () -> instant.set(NOW.plusSeconds(31));
        var connector = new PinnedSocketConnector(testPolicyProvider(), new RecordingSocketFactory(socket),
                SSLContext.getDefault().getSocketFactory(), advancingClock);
        var validated = destination("http", List.of(ip("8.8.8.8")), NOW.plusSeconds(30));

        assertThrows(IOException.class,
                () -> connector.connect(validated, Duration.ofSeconds(1), Duration.ofSeconds(2)));
        assertTrue(socket.closed, "socket must be closed if the DNS plan expires while connecting");
    }

    @Test
    void rejectsRevokedPolicyBeforeOpeningSocket() throws Exception {
        var socket = new RecordingSocket();
        EgressPolicy revoked = new EgressPolicy("tenant-test", "policy-test", Set.of("other.example.com"),
                Set.of("http"), Set.of(80), Duration.ofSeconds(30));
        var connector = new PinnedSocketConnector(
                (tenant, id) -> CompletableFuture.completedFuture(Optional.of(revoked)),
                new RecordingSocketFactory(socket), SSLContext.getDefault().getSocketFactory(),
                Clock.fixed(NOW, ZoneOffset.UTC));

        assertThrows(IOException.class,
                () -> connector.connect(destination("http", List.of(ip("8.8.8.8")), NOW.plusSeconds(30)),
                        Duration.ofSeconds(1), Duration.ofSeconds(2)));
        assertFalse(socket.closed, "no socket should be created or closed when policy rejects before connect");
    }

    @Test
    void revalidatesPolicyBeforeEveryFailoverAddress() throws Exception {
        var first = new RecordingSocket();
        first.failConnect = true;
        var second = new RecordingSocket();
        var policyCalls = new AtomicInteger();
        EgressPolicy allowed = new EgressPolicy("tenant-test", "policy-test", Set.of("api.example.com"),
                Set.of("http"), Set.of(80), Duration.ofSeconds(30));
        EgressPolicy revoked = new EgressPolicy("tenant-test", "policy-test", Set.of("other.example.com"),
                Set.of("http"), Set.of(80), Duration.ofSeconds(30));
        var connector = new PinnedSocketConnector(
                (tenant, id) -> CompletableFuture.completedFuture(
                        Optional.of(policyCalls.incrementAndGet() == 1 ? allowed : revoked)),
                new RecordingSocketFactory(first, second), SSLContext.getDefault().getSocketFactory(),
                Clock.fixed(NOW, ZoneOffset.UTC));

        assertThrows(IOException.class,
                () -> connector.connect(destination("http", List.of(ip("8.8.8.8"), ip("1.1.1.1")),
                        NOW.plusSeconds(30)), Duration.ofSeconds(1), Duration.ofSeconds(2)));
        assertTrue(first.closed);
        assertFalse(second.closed);
        assertEquals(2, policyCalls.get(), "policy must be checked again before the second address");
    }

    @Test
    void closesConnectedSocketWhenPolicyIsRevokedDuringConnect() throws Exception {
        var current = new AtomicReference<>(new EgressPolicy("tenant-test", "policy-test",
                Set.of("api.example.com"), Set.of("http"), Set.of(80), Duration.ofSeconds(30)));
        var socket = new RecordingSocket();
        socket.afterConnect = () -> current.set(new EgressPolicy("tenant-test", "policy-test",
                Set.of("other.example.com"), Set.of("http"), Set.of(80), Duration.ofSeconds(30)));
        var connector = new PinnedSocketConnector(
                (tenant, id) -> CompletableFuture.completedFuture(Optional.of(current.get())),
                new RecordingSocketFactory(socket), SSLContext.getDefault().getSocketFactory(),
                Clock.fixed(NOW, ZoneOffset.UTC));

        assertThrows(IOException.class,
                () -> connector.connect(destination("http", List.of(ip("8.8.8.8")), NOW.plusSeconds(30)),
                        Duration.ofSeconds(1), Duration.ofSeconds(2)));
        assertTrue(socket.closed, "a socket established across a policy change must not be returned");
    }

    @Test
    void policyChangeClosesAnAlreadyReturnedConnection() throws Exception {
        var registry = new ActiveConnectionRegistry();
        var socket = new RecordingSocket();
        var connector = new PinnedSocketConnector(testPolicyProvider(), registry,
                new RecordingSocketFactory(socket), SSLContext.getDefault().getSocketFactory(),
                Clock.fixed(NOW, ZoneOffset.UTC));
        PinnedConnection connection = connector.connect(
                destination("http", List.of(ip("8.8.8.8")), NOW.plusSeconds(30)),
                Duration.ofSeconds(1), Duration.ofSeconds(2));

        var change = registry.beginPolicyChange("tenant-test", "policy-test");
        assertTrue(socket.closed, "policy change must close the active transport socket");
        assertThrows(IOException.class, () -> registry.revision("tenant-test", "policy-test"),
                "new connections remain blocked until the policy update is committed");
        change.complete();
        connection.close();
    }

    @Test
    void failedSocketCloseKeepsPolicyBlockedAndCanBeRetried() throws Exception {
        var registry = new ActiveConnectionRegistry();
        var socket = new RecordingSocket();
        socket.failCloseCount = 1;
        var connector = new PinnedSocketConnector(testPolicyProvider(), registry,
                new RecordingSocketFactory(socket), SSLContext.getDefault().getSocketFactory(),
                Clock.fixed(NOW, ZoneOffset.UTC));
        PinnedConnection connection = connector.connect(
                destination("http", List.of(ip("8.8.8.8")), NOW.plusSeconds(30)),
                Duration.ofSeconds(1), Duration.ofSeconds(2));

        assertThrows(IOException.class, () -> registry.beginPolicyChange("tenant-test", "policy-test"));
        assertThrows(IOException.class, () -> registry.revision("tenant-test", "policy-test"));
        var retry = registry.beginPolicyChange("tenant-test", "policy-test");
        assertTrue(socket.closed);
        retry.complete();
        connection.close();
    }

    @Test
    void policyChangeBetweenPolicyCheckAndRegistrationClosesUnregisteredSocket() throws Exception {
        var registry = new ActiveConnectionRegistry();
        var socket = new RecordingSocket();
        EgressPolicy allowed = new EgressPolicy("tenant-test", "policy-test", Set.of("api.example.com"),
                Set.of("http"), Set.of(80), Duration.ofSeconds(30));
        var provider = (EgressPolicyProvider) (tenant, id) -> {
            try {
                registry.beginPolicyChange(tenant, id);
            } catch (IOException exception) {
                throw new IllegalStateException(exception);
            }
            return CompletableFuture.completedFuture(Optional.of(allowed));
        };
        var connector = new PinnedSocketConnector(provider, registry,
                new RecordingSocketFactory(socket), SSLContext.getDefault().getSocketFactory(),
                Clock.fixed(NOW, ZoneOffset.UTC));

        assertThrows(IOException.class,
                () -> connector.connect(destination("http", List.of(ip("8.8.8.8")), NOW.plusSeconds(30)),
                        Duration.ofSeconds(1), Duration.ofSeconds(2)));
        assertTrue(socket.closed, "a stale policy revision must not be registered or connected");
    }

    @Test
    void enforcesTimeoutBounds() throws Exception {
        var connector = new PinnedSocketConnector(testPolicyProvider(), new RecordingSocketFactory(new RecordingSocket()),
                SSLContext.getDefault().getSocketFactory(), Clock.fixed(NOW, ZoneOffset.UTC));
        var destination = destination("http", List.of(ip("8.8.8.8")), NOW.plusSeconds(30));

        assertThrows(IllegalArgumentException.class,
                () -> connector.connect(destination, Duration.ZERO, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class,
                () -> connector.connect(destination, Duration.ofSeconds(1), Duration.ofMinutes(6)));
    }

    private static EgressPolicyProvider testPolicyProvider() {
        return (tenant, id) -> CompletableFuture.completedFuture(Optional.of(
                new EgressPolicy(tenant, id, Set.of("api.example.com"),
                        Set.of("http", "https"), Set.of(80, 443), Duration.ofSeconds(30))));
    }

    private static ValidatedDestination destination(String scheme, List<InetAddress> addresses, Instant expiry) {
        return ValidatedDestinationFixture.create(scheme, "api.example.com", scheme.equals("https") ? 443 : 80,
                addresses, expiry);
    }

    private static InetAddress ip(String value) {
        try {
            return InetAddress.getByName(value);
        } catch (IOException failure) {
            throw new IllegalArgumentException("Invalid numeric IP fixture: " + value, failure);
        }
    }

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
        private int failCloseCount;
        private Runnable afterConnect;

        @Override public void connect(SocketAddress endpoint, int timeout) throws IOException {
            connectedTo = endpoint;
            if (failConnect) throw new IOException("simulated connect failure");
            if (afterConnect != null) afterConnect.run();
        }
        @Override public synchronized void close() throws IOException {
            if (failCloseCount > 0) {
                failCloseCount--;
                throw new IOException("simulated socket close failure");
            }
            closed = true;
        }
    }
}