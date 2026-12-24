package tech.kayys.wayang.integration.http.transport;

import java.net.IDN;
import java.util.List;
import java.util.Objects;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;

/** Builds strict HTTPS peer-identity parameters without changing the already-pinned TCP peer. */
public final class TlsParameters {
    private TlsParameters() {}

    public static SSLParameters forHostname(SSLParameters base, String approvedHostname) {
        Objects.requireNonNull(base, "base");
        if (approvedHostname == null || approvedHostname.isBlank()) {
            throw new IllegalArgumentException("approvedHostname must not be blank");
        }
        String ascii = IDN.toASCII(approvedHostname, IDN.USE_STD3_ASCII_RULES);
        if (ascii.isBlank() || ascii.indexOf(':') >= 0 || ascii.indexOf('/') >= 0) {
            throw new IllegalArgumentException("approvedHostname must be a DNS hostname");
        }
        SSLParameters parameters = new SSLParameters();
        parameters.setCipherSuites(base.getCipherSuites());
        parameters.setProtocols(base.getProtocols());
        parameters.setAlgorithmConstraints(base.getAlgorithmConstraints());
        parameters.setEndpointIdentificationAlgorithm("HTTPS");
        parameters.setServerNames(List.of(new SNIHostName(ascii)));
        parameters.setUseCipherSuitesOrder(base.getUseCipherSuitesOrder());
        parameters.setNeedClientAuth(base.getNeedClientAuth());
        parameters.setWantClientAuth(base.getWantClientAuth());
        parameters.setEnableRetransmissions(base.getEnableRetransmissions());
        parameters.setMaximumPacketSize(base.getMaximumPacketSize());
        return parameters;
    }
}