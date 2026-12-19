package tech.kayys.wayang.generator.host.protocol;

import java.util.Objects;
import java.util.function.Predicate;

/**
 * Verifies a worker HELLO against identity and API compatibility selected by the trusted host.
 *
 * <p>The worker's HELLO is an assertion only. It can neither select a package nor alter the
 * expected provider identity. The supplied compatibility predicate must be derived from the
 * already verified provider manifest and the host's provider-API compatibility implementation.</p>
 */
public final class WorkerHandshakeVerifier {
    private final String expectedProviderId;
    private final Predicate<String> acceptedApiVersion;

    public WorkerHandshakeVerifier(String expectedProviderId, Predicate<String> acceptedApiVersion) {
        if (expectedProviderId == null || !expectedProviderId.matches("[a-z][a-z0-9]*(\\.[a-z][a-z0-9-]*)+")) {
            throw new IllegalArgumentException("expectedProviderId must be a reverse-domain provider ID");
        }
        this.expectedProviderId = expectedProviderId;
        this.acceptedApiVersion = Objects.requireNonNull(acceptedApiVersion, "acceptedApiVersion");
    }

    public void verify(WorkerPayloadCodec.Hello hello) {
        Objects.requireNonNull(hello, "hello");
        if (!expectedProviderId.equals(hello.providerId())) {
            throw new SecurityException("Worker HELLO provider identity does not match the verified provider");
        }
        final boolean compatible;
        try {
            compatible = acceptedApiVersion.test(hello.providerApiVersion());
        } catch (RuntimeException failure) {
            throw new SecurityException("Worker provider API compatibility could not be established", failure);
        }
        if (!compatible) {
            throw new SecurityException("Worker provider API version is not compatible with the verified manifest");
        }
    }
}
