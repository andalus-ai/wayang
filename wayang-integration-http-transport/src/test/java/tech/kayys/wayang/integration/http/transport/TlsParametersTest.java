package tech.kayys.wayang.integration.http.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import org.junit.jupiter.api.Test;

class TlsParametersTest {
    @Test
    void bindsSniAndHttpsEndpointIdentificationToApprovedHostname() {
        SSLParameters parameters = TlsParameters.forHostname(new SSLParameters(), "api.example.com");

        assertEquals("HTTPS", parameters.getEndpointIdentificationAlgorithm());
        assertEquals(List.of(new SNIHostName("api.example.com")), parameters.getServerNames());
    }

    @Test
    void rejectsBlankOrMalformedHostnames() {
        assertThrows(IllegalArgumentException.class,
                () -> TlsParameters.forHostname(new SSLParameters(), " "));
        assertThrows(IllegalArgumentException.class,
                () -> TlsParameters.forHostname(new SSLParameters(), "api.example.com/path"));
    }

    @Test
    void preservesExistingTlsRestrictionsWhenApplyingApprovedHostname() {
        SSLParameters original = new SSLParameters();
        original.setProtocols(new String[] {"TLSv1.3"});
        original.setCipherSuites(new String[] {"TLS_AES_128_GCM_SHA256"});
        original.setNeedClientAuth(true);

        SSLParameters configured = TlsParameters.forHostname(original, "api.example.com");

        assertEquals(List.of("TLSv1.3"), List.of(configured.getProtocols()));
        assertEquals(List.of("TLS_AES_128_GCM_SHA256"), List.of(configured.getCipherSuites()));
        assertEquals("HTTPS", configured.getEndpointIdentificationAlgorithm());
        assertEquals(List.of(new SNIHostName("api.example.com")), configured.getServerNames());
        assertTrue(configured.getNeedClientAuth());
    }
}
