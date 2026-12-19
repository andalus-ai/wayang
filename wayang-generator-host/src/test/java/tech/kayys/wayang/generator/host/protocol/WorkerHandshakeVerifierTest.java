package tech.kayys.wayang.generator.host.protocol;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WorkerHandshakeVerifierTest {
    @Test
    void acceptsOnlyTheHostSelectedProviderAndManifestCompatibleApi() {
        WorkerHandshakeVerifier verifier = new WorkerHandshakeVerifier(
                "tech.kayys.quarkus", version -> version.equals("1.2.0"));
        assertDoesNotThrow(() -> verifier.verify(new WorkerPayloadCodec.Hello("tech.kayys.quarkus", "1.2.0")));
        assertThrows(SecurityException.class,
                () -> verifier.verify(new WorkerPayloadCodec.Hello("tech.kayys.other", "1.2.0")));
        assertThrows(SecurityException.class,
                () -> verifier.verify(new WorkerPayloadCodec.Hello("tech.kayys.quarkus", "2.0.0")));
    }

    @Test
    void failsClosedWhenCompatibilityEvaluationFails() {
        WorkerHandshakeVerifier verifier = new WorkerHandshakeVerifier(
                "tech.kayys.quarkus", version -> { throw new IllegalStateException("bad manifest"); });
        assertThrows(SecurityException.class,
                () -> verifier.verify(new WorkerPayloadCodec.Hello("tech.kayys.quarkus", "1.2.0")));
    }
}
