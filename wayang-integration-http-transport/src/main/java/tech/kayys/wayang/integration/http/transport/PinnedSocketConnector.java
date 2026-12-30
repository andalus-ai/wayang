package tech.kayys.wayang.integration.http.transport;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.net.SocketFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import tech.kayys.wayang.integration.egress.EgressPolicy;
import tech.kayys.wayang.integration.egress.EgressPolicyProvider;
import tech.kayys.wayang.integration.egress.ValidatedDestination;

/**
 * Opens TCP only against resolver-issued numeric socket targets. The current tenant-scoped policy is
 * re-read before every address attempt and after connect/TLS, so a policy change cannot silently
 * authorize a later failover target or leave a newly established socket returned after revocation.
 * HTTPS layers TLS over the connected numeric socket while retaining the approved hostname for SNI
 * and HTTPS endpoint identification.
 */
public final class PinnedSocketConnector {
    private static final int MAX_CONNECT_TIMEOUT_MILLIS = 120_000;
    private static final int MAX_READ_TIMEOUT_MILLIS = 300_000;

    private final EgressPolicyProvider policies;
    private final SocketFactory socketFactory;
    private final SSLSocketFactory sslSocketFactory;
    private final Clock clock;

    public PinnedSocketConnector(EgressPolicyProvider policies) {
        this(policies, SocketFactory.getDefault(), defaultSslSocketFactory(), Clock.systemUTC());
    }

    PinnedSocketConnector(
            EgressPolicyProvider policies, SocketFactory socketFactory,
            SSLSocketFactory sslSocketFactory, Clock clock) {
        this.policies = Objects.requireNonNull(policies, "policies");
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
            requireCurrentPolicy(destination, connectMillis);
            Socket raw = socketFactory.createSocket();
            try {
                raw.setSoTimeout(readMillis);
                // target is already resolved; never replace this with hostname-based connect.
                raw.connect(target, connectMillis);
                Socket connected = destination.scheme().equals("https")
                        ? secure(raw, destination.hostname(), destination.port(), readMillis)
                        : raw;
                requireFresh(destination);
                requireCurrentPolicy(destination, connectMillis);
                return new PinnedConnection(connected, target, destination.hostname());
            } catch (IOException | RuntimeException exception) {
                try { raw.close(); } catch (IOException closeFailure) { exception.addSuppressed(closeFailure); }
                if (exception instanceof PolicyAuthorizationException policyFailure) {
                    throw policyFailure;
                }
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

    private void requireCurrentPolicy(ValidatedDestination destination, int timeoutMillis) throws IOException {
        try {
            Optional<EgressPolicy> current = Objects.requireNonNull(
                    policies.findPolicy(destination.tenantId(), destination.policyId()),
                    "egress policy provider returned null stage").toCompletableFuture().get(timeoutMillis, TimeUnit.MILLISECONDS);
            EgressPolicy policy = Objects.requireNonNull(current, "egress policy provider returned null result")
                    .orElseThrow(() -> new SecurityException("egress policy no longer exists"));
            if (!policy.tenantId().equals(destination.tenantId())
                    || !policy.policyId().equals(destination.policyId())
                    || !policy.allowedHosts().contains(destination.hostname())
                    || !policy.allowedSchemes().contains(destination.scheme())
                    || !policy.allowedPorts().contains(destination.port())) {
                throw new SecurityException("destination is no longer authorized by the current egress policy");
            }
            requireFresh(destination);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new PolicyAuthorizationException("interrupted while revalidating egress policy", exception);
        } catch (ExecutionException | TimeoutException | RuntimeException exception) {
            throw new PolicyAuthorizationException("current egress policy could not authorize destination", exception);
        }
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

    private static final class PolicyAuthorizationException extends IOException {
        private PolicyAuthorizationException(String message, Throwable cause) { super(message, cause); }
    }
}