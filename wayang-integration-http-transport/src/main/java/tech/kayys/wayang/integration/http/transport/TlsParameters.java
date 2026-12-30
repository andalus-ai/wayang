package tech.kayys.wayang.integration.http.transport;

import java.net.IDN;
import java.util.List;
import java.util.Objects;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;

/** Builds strict HTTPS peer-identity parameters without changing the already-pinned TCP peer. */
public final class TlsParameters {
    private TlsParameters() {}

    public static SSLParameters forHostname(SSLParameters parameters, String approvedHostname) {
        Objects.requireNonNull(parameters, "parameters");
        if (approvedHostname == null || approvedHostname.isBlank()) {
            throw new IllegalArgumentException("approvedHostname must not be blank");
        }
        String ascii = IDN.toASCII(approvedHostname, IDN.USE_STD3_ASCII_RULES);
        if (ascii.isBlank() || ascii.indexOf(':') >= 0 || ascii.indexOf('/') >= 0
                || ascii.indexOf('*') >= 0 || ascii.indexOf('@') >= 0) {
            throw new IllegalArgumentException("approvedHostname must be a DNS hostname");
        }
        // Mutate the socket-provided parameters so provider-specific TLS settings are preserved.
        parameters.setEndpointIdentificationAlgorithm("HTTPS");
        parameters.setServerNames(List.of(new SNIHostName(ascii)));
        return parameters;
    }
}