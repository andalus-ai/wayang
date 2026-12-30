package tech.kayys.wayang.integration.http.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.SocketFactory;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.ExtendedSSLSession;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SNIServerName;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.Test;
import tech.kayys.wayang.integration.egress.ValidatedDestination;
import tech.kayys.wayang.integration.egress.ValidatedDestinationFixture;

/**
 * Exercises JSSE certificate-chain and hostname verification over loopback only.
 * The embedded PKCS12 key and self-signed certificate are test fixtures, never production credentials.
 */
class HttpTransportTlsHandshakeIntegrationTest {
    private static final char[] KEYSTORE_PASSWORD = "changeit".toCharArray();

    @Test
    void completesTrustedHandshakeAndSendsApprovedHostnameAsSni() throws Exception {
        SSLContext serverContext = serverContext();
        SSLContext trustedClientContext = trustedClientContext();
        try (SSLServerSocket server = server(serverContext);
             ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<List<String>> serverSni = acceptAndHandshake(server, executor);
            PinnedSocketConnector connector = connector(trustedClientContext);

            try (PinnedConnection connection = connector.connect(
                    destination("localhost", server.getLocalPort()),
                    Duration.ofSeconds(2), Duration.ofSeconds(2))) {
                assertEquals("localhost", connection.hostname());
            }

            assertEquals(List.of("localhost"), serverSni.get(3, TimeUnit.SECONDS));
        }
    }

    @Test
    void rejectsCertificateWhenApprovedHostnameDoesNotMatchSan() throws Exception {
        try (SSLServerSocket server = server(serverContext());
             ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<List<String>> serverHandshake = acceptAndHandshake(server, executor);
            PinnedSocketConnector connector = connector(trustedClientContext());

            assertThrows(SSLHandshakeException.class, () -> connector.connect(
                    destination("wrong.example", server.getLocalPort()),
                    Duration.ofSeconds(2), Duration.ofSeconds(2)));
            assertThrows(ExecutionException.class, () -> serverHandshake.get(3, TimeUnit.SECONDS));
        }
    }

    @Test
    void rejectsSelfSignedCertificateWhenItIsNotInClientTrustStore() throws Exception {
        try (SSLServerSocket server = server(serverContext());
             ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<List<String>> serverHandshake = acceptAndHandshake(server, executor);
            PinnedSocketConnector connector = connector(SSLContext.getDefault());

            assertThrows(SSLHandshakeException.class, () -> connector.connect(
                    destination("localhost", server.getLocalPort()),
                    Duration.ofSeconds(2), Duration.ofSeconds(2)));
            assertThrows(ExecutionException.class, () -> serverHandshake.get(3, TimeUnit.SECONDS));
        }
    }

    private static PinnedSocketConnector connector(SSLContext clientContext) {
        return new PinnedSocketConnector(
                SocketFactory.getDefault(), clientContext.getSocketFactory(), java.time.Clock.systemUTC());
    }

    private static SSLServerSocket server(SSLContext context) throws Exception {
        SSLServerSocket server = (SSLServerSocket) context.getServerSocketFactory()
                .createServerSocket(0, 1, InetAddress.getLoopbackAddress());
        server.setNeedClientAuth(false);
        return server;
    }

    private static Future<List<String>> acceptAndHandshake(
            SSLServerSocket server, ExecutorService executor) {
        return executor.submit(() -> {
            try (SSLSocket accepted = (SSLSocket) server.accept()) {
                accepted.setSoTimeout(2_000);
                accepted.startHandshake();
                ExtendedSSLSession session = (ExtendedSSLSession) accepted.getSession();
                return session.getRequestedServerNames().stream()
                        .filter(SNIHostName.class::isInstance)
                        .map(SNIHostName.class::cast)
                        .map(SNIHostName::getAsciiName)
                        .toList();
            }
        });
    }

    private static ValidatedDestination destination(String hostname, int port) {
        return ValidatedDestinationFixture.create(
                "https", hostname, port, List.of(InetAddress.getLoopbackAddress()),
                Instant.now().plusSeconds(30));
    }

    private static SSLContext serverContext() throws Exception {
        byte[] encoded = resource("tls-test-server.p12.b64");
        byte[] pkcs12 = Base64.getMimeDecoder().decode(encoded);
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(new ByteArrayInputStream(pkcs12), KEYSTORE_PASSWORD);

        KeyManagerFactory keyManagers = KeyManagerFactory.getInstance(
                KeyManagerFactory.getDefaultAlgorithm());
        keyManagers.init(keyStore, KEYSTORE_PASSWORD);

        SSLContext context = SSLContext.getInstance("TLS");
        context.init(keyManagers.getKeyManagers(), null, null);
        return context;
    }

    private static SSLContext trustedClientContext() throws Exception {
        byte[] encoded = resource("tls-test-server.der.b64");
        byte[] der = Base64.getMimeDecoder().decode(encoded);
        X509Certificate certificate = (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(der));

        KeyStore trustStore = KeyStore.getInstance(KeyStore.getDefaultType());
        trustStore.load(null, null);
        trustStore.setCertificateEntry("wayang-loopback-test", certificate);

        TrustManagerFactory trustManagers = TrustManagerFactory.getInstance(
                TrustManagerFactory.getDefaultAlgorithm());
        trustManagers.init(trustStore);

        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, trustManagers.getTrustManagers(), null);
        return context;
    }

    private static byte[] resource(String name) throws Exception {
        try (InputStream input = HttpTransportTlsHandshakeIntegrationTest.class
                .getResourceAsStream("/" + name)) {
            if (input == null) {
                throw new IllegalStateException("Missing TLS test fixture: " + name);
            }
            return input.readAllBytes();
        }
    }
}
