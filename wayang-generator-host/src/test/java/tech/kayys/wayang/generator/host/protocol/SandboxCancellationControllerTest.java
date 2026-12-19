package tech.kayys.wayang.generator.host.protocol;

import org.junit.jupiter.api.Test;
import tech.kayys.wayang.generator.host.sandbox.*;

import java.io.*;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SandboxCancellationControllerTest {
    @Test
    void cooperativeExitDoesNotEscalate() throws Exception {
        FakeSession session = new FakeSession(Optional.of(new SandboxExit(0, false, false, false)));
        var outcome = new SandboxCancellationController().cancel(session, 1, 8192, UUID.randomUUID(),
                "user.request", new SandboxCancellationController.Policy(Duration.ofMillis(10), Duration.ofMillis(10)));
        assertEquals(SandboxCancellationController.Outcome.COOPERATIVE_EXIT, outcome);
        assertEquals(0, session.terminationRequests.get());
        assertFalse(session.killed);
        ProtocolFrame cancel = FrameCodec.read(new ByteArrayInputStream(session.commands.toByteArray()), 1, 8192);
        assertEquals(ProtocolFrameType.CANCEL, cancel.type());
        assertEquals("user.request", LifecyclePayloadCodec.decodeCancel(cancel.payload()).reasonCode());
    }

    @Test
    void escalatesToGracefulTerminationThenWholeSandboxKill() throws Exception {
        FakeSession session = new FakeSession(Optional.empty(), Optional.empty());
        var outcome = new SandboxCancellationController().cancel(session, 1, 8192, UUID.randomUUID(),
                "deadline.exceeded", new SandboxCancellationController.Policy(Duration.ZERO, Duration.ZERO));
        assertEquals(SandboxCancellationController.Outcome.FORCE_KILLED, outcome);
        assertEquals(1, session.terminationRequests.get());
        assertTrue(session.killed);
    }

    @Test
    void rejectsUnboundedGrace() {
        assertThrows(IllegalArgumentException.class, () -> new SandboxCancellationController.Policy(
                Duration.ofSeconds(61), Duration.ZERO));
    }

    private static final class FakeSession implements SandboxSession {
        private final ByteArrayOutputStream commands = new ByteArrayOutputStream();
        private final Optional<SandboxExit>[] exits;
        private final AtomicInteger terminationRequests = new AtomicInteger();
        private boolean killed;
        private int waits;

        @SafeVarargs FakeSession(Optional<SandboxExit>... exits) { this.exits = exits; }
        @Override public IsolationAttestation attestation() { return null; }
        @Override public OutputStream protocolInput() { return commands; }
        @Override public InputStream protocolOutput() { return InputStream.nullInputStream(); }
        @Override public InputStream diagnosticOutput() { return InputStream.nullInputStream(); }
        @Override public void requestTermination() { terminationRequests.incrementAndGet(); }
        @Override public Optional<SandboxExit> awaitTermination(Duration timeout) {
            return waits < exits.length ? exits[waits++] : Optional.empty();
        }
        @Override public void kill() { killed = true; }
        @Override public void close() { }
    }
}
