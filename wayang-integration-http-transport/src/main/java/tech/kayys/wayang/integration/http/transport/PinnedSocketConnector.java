package tech.kayys.wayang.integration.http.transport;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import javax.net.SocketFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import tech.kayys.wayang.integration.egress.ValidatedDestination;

/**
 * Opens TCP only against resolver-issued numeric socket targets. HTTPS layers TLS over that connected
 * socket, using the approved DNS hostname for SNI and HTTPS endpoint identification. This is not an
 * HTTP client and does not construct requests, headers, redirects, or payloads.
 */
public final class PinnedSocketConnector {
    private static final int MAX_CONNECT_TIMEOUT_MILLIS = 120_000;
    private static final int MAX_READ_TIMEOUT_MILLIS = 300_000;

    private final SocketFactory socketFactory;
    private final SSLSocketFactory sslSocketFactory;
    private final Clock clock;

    public PinnedSocketConnector() {
        this(SocketFactory.getDefault(), defaultSslSocketFactory(), Clock.systemUTC());
    }

    PinnedSocketConnector(SocketFactory socketFactory, SSLSocketFactory sslSocketFactory, Clock clock) {
        this.socketFactory = Objects.requireNonNull(socketFactory, "socketFactory");
        this.sslSocketFactory = Objects.requireNonNull(sslSocketFactory, "sslSocketFactory");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public PinnedConnection connect(
            ValidatedDestination destination, Duration connectTimeout, Duration readTimeout) throws IOException {
        Objects.requireNonNull(destination, "destination");
        int connectMillis = boundedMillis(connectTimeout, MAX_CONNECT_TIMEOUT_MILLIS, "connectTimeout");
        int readMillis = boundedMillis(readTimeout, MAX_READ_TIMEOUT_MILLIS, "readTimeout");
        if (!destination.scheme().equals("http") && !destination.scheme().equals("https")) {
            throw new IllegalArgumentException("unsupported destination scheme");
        }

        IOException failure = null;
        for (InetSocketAddress target : destination.socketAddresses()) {
            requireFresh(destination);
            Socket raw = socketFactory.createSocket();
            try {
                raw.setSoTimeout(readMillis);
                // target is already resolved; this call must never be replaced with hostname-based connect.
                raw.connect(target, connectMillis);
                Socket connected = destination.scheme().equals("https")
                        ? secure(raw, destination.hostname(), destination.port(), readMillis)
                        : raw;
                requireFresh(destination);
                return new PinnedConnection(connected, target, destination.hostname());
            } catch (IOException | RuntimeException exception) {
                try { raw.close(); } catch (IOException closeFailure) { exception.addSuppressed(closeFailure); }
                if (exception instanceof IOException ioException) {
                    if (failure == null) failure = ioException;
                    else failure.addSuppressed(ioException);
                } else {
                    throw exception;
                }
            }
        }
        if (failure != null) throw failure;
        throw new IOException("validated destination contained no socket targets");
    }

    private Socket secure(Socket connected, String hostname, int port, int readMillis) throws IOException {
        SSLSocket tls = (SSLSocket) sslSocketFactory.createSocket(connected, hostname, port, true);
        try {
            tls.setSoTimeout(readMillis);
            tls.setSSLParameters(TlsParameters.forHostname(tls.getSSLParameters(), hostname));
            tls.startHandshake();
            return tls;
        } catch (IOException | RuntimeException exception) {
            try { tls.close(); } catch (IOException closeFailure) { exception.addSuppressed(closeFailure); }
            throw exception;
        }
    }

    private void requireFresh(ValidatedDestination destination) throws IOException {
        Instant now = clock.instant();
        if (!destination.isFreshAt(now)) throw new IOException("validated destination expired before connection");
    }

    private static int boundedMillis(Duration timeout, int maximum, String name) {
        Objects.requireNonNull(timeout, name);
        if (timeout.isNegative() || timeout.isZero() || timeout.toMillis() < 1 || timeout.toMillis() > maximum) {
            throw new IllegalArgumentException(name + " must be between 1 and " + maximum + " milliseconds");
        }
        return Math.toIntExact(timeout.toMillis());
    }

    private static SSLSocketFactory defaultSslSocketFactory() {
        try { return SSLContext.getDefault().getSocketFactory(); }
        catch (Exception exception) { throw new IllegalStateException("default TLS context is unavailable", exception); }
    }
}