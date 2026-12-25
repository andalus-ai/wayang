package tech.kayys.wayang.integration.http.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import javax.net.ssl.SSLParameters;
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
}