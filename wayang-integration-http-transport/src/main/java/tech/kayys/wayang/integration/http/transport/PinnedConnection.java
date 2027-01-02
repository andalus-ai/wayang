package tech.kayys.wayang.integration.http.transport;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Objects;

/** Owns a socket opened for one resolver-issued destination. Closing this handle closes the socket. */
public final class PinnedConnection implements AutoCloseable {
    private final Socket socket;
    private final InetSocketAddress remoteAddress;
    private final String hostname;
    private final ActiveConnectionRegistry.Lease lease;

    PinnedConnection(
            Socket socket, InetSocketAddress remoteAddress, String hostname, ActiveConnectionRegistry.Lease lease) {
        this.socket = Objects.requireNonNull(socket, "socket");
        this.remoteAddress = Objects.requireNonNull(remoteAddress, "remoteAddress");
        this.hostname = Objects.requireNonNull(hostname, "hostname");
        this.lease = Objects.requireNonNull(lease, "lease");
    }

    /** Socket for a bounded HTTP codec; callers must not replace its remote peer or re-resolve the host. */
    public Socket socket() { return socket; }
    public InetSocketAddress remoteAddress() { return remoteAddress; }
    /** Approved DNS hostname, retained for TLS identity and HTTP authority. */
    public String hostname() { return hostname; }

    @Override
    public void close() throws IOException { lease.close(); }
}