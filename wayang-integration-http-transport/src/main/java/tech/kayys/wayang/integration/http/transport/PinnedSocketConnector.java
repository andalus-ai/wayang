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
    private final ActiveConnectionRegistry activeConnections;
    private final SocketFactory socketFactory;
    private final SSLSocketFactory sslSocketFactory;
    private final Clock clock;

    /**
     * Backward-compatible convenience constructor. Production policy administration should prefer
     * the shared-registry constructor or obtain this connector's registry via
     * {@link #activeConnectionRegistry()}.
     */
    public PinnedSocketConnector(EgressPolicyProvider policies) {
        this(policies, new ActiveConnectionRegistry());
    }

    public PinnedSocketConnector(EgressPolicyProvider policies, ActiveConnectionRegistry activeConnections) {
        this(policies, activeConnections, SocketFactory.getDefault(), defaultSslSocketFactory(), Clock.systemUTC());
    }

    PinnedSocketConnector(
            EgressPolicyProvider policies, SocketFactory socketFactory,
            SSLSocketFactory sslSocketFactory, Clock clock) {
        this(policies, new ActiveConnectionRegistry(), socketFactory, sslSocketFactory, clock);
    }

    PinnedSocketConnector(
            EgressPolicyProvider policies, ActiveConnectionRegistry activeConnections, SocketFactory socketFactory,
            SSLSocketFactory sslSocketFactory, Clock clock) {
        this.policies = Objects.requireNonNull(policies, "policies");
        this.activeConnections = Objects.requireNonNull(activeConnections, "activeConnections");
        this.socketFactory = Objects.requireNonNull(socketFactory, "socketFactory");
        this.sslSocketFactory = Objects.requireNonNull(sslSocketFactory, "sslSocketFactory");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Registry used by this connector; share it with the policy administration lifecycle. */
    public ActiveConnectionRegistry activeConnectionRegistry() {
        return activeConnections;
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
            long policyRevision = activeConnections.revision(destination.tenantId(), destination.policyId());
            requireCurrentPolicy(destination, connectMillis);
            Socket raw = socketFactory.createSocket();
            ActiveConnectionRegistry.Lease lease = null;
            try {
                lease = activeConnections.register(
                        destination.tenantId(), destination.policyId(), policyRevision, raw);
                raw.setSoTimeout(readMillis);
                // target is already resolved; never replace this with hostname-based connect.
                raw.connect(target, connectMillis);
                Socket connected = destination.scheme().equals("https")
                        ? secure(raw, destination.hostname(), destination.port(), readMillis)
                        : raw;
                requireFresh(destination);
                requireCurrentPolicy(destination, connectMillis);
                if (!lease.isActive()) {
                    throw new PolicyAuthorizationException("egress policy changed while the connection was opening", null);
                }
                return new PinnedConnection(connected, target, destination.hostname(), lease);
            } catch (IOException | RuntimeException exception) {
                try {
                    if (lease != null) lease.close();
                    else raw.close();
                } catch (IOException closeFailure) { exception.addSuppressed(closeFailure); }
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