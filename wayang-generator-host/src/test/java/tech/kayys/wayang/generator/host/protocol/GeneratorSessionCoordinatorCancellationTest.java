package tech.kayys.wayang.generator.host.protocol;

import org.junit.jupiter.api.Test;
import tech.kayys.wayang.generator.host.sandbox.*;
import tech.kayys.wayang.generator.spi.PlannedOutput;

import java.io.*;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class GeneratorSessionCoordinatorCancellationTest {
    @Test
    void cancellationDuringBlockedFrameReadSendsCancelThenKillsWholeSandboxAndDiscardsStaging()
            throws Exception {
        UUID attempt = UUID.randomUUID();
        SandboxPolicy policy = policy();
        BlockingInputStream protocolOutput = new BlockingInputStream();
        NeverExitSession session = new NeverExitSession(protocolOutput, attestation(policy));
        PlannedOutput planned = new PlannedOutput("src/Main.java", "source.java",
                PlannedOutput.Ownership.GENERATED, PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED);
        BoundedOutputTransferReceiver receiver = new BoundedOutputTransferReceiver(
                (output, input) -> fail("No output should be accepted before the handshake"),
                new BoundedOutputTransferReceiver.Limits(1024, 2048, 10));
        GeneratorSessionCoordinator.Request request = new GeneratorSessionCoordinator.Request(
                attempt, 1, 8192, Duration.ofSeconds(5), policy,
                "tech.kayys.quarkus", "java.service", new byte[]{1}, new byte[]{2},
                new WorkerHandshakeVerifier("tech.kayys.quarkus", "1.2.0"::equals),
                new AuthorizedOutputCatalog(List.of(planned)), receiver,
                new DiagnosticStreamGuard(new DiagnosticStreamGuard.Limits(10, 4096, 1024)), ignored -> { });
        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicBoolean stagingClosed = new AtomicBoolean();

        Thread cancellationRequester = new Thread(() -> {
            try {
                assertTrue(protocolOutput.readStarted.await(2, TimeUnit.SECONDS),
                        "coordinator did not enter the protocol read");
                cancelled.set(true);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                fail(interrupted);
            }
        });
        cancellationRequester.start();

        assertThrows(CancellationException.class, () -> new GeneratorSessionCoordinator().execute(
                session, request, () -> stagingClosed.set(true), cancelled::get,
                new SandboxCancellationController.Policy(Duration.ZERO, Duration.ZERO)));
        cancellationRequester.join(2_000);

        assertFalse(cancellationRequester.isAlive());
        assertTrue(session.killed.get(), "whole sandbox must be killed when cooperative/graceful exit is absent");
        assertTrue(session.closed.get());
        assertTrue(stagingClosed.get());
        ProtocolFrame cancel = FrameCodec.read(new ByteArrayInputStream(session.written.toByteArray()), 1, 8192);
        assertEquals(ProtocolFrameType.CANCEL, cancel.type());
        assertEquals(attempt, cancel.messageId());
        assertEquals("host.cancelled", LifecyclePayloadCodec.decodeCancel(cancel.payload()).reasonCode());
    }

    private static SandboxPolicy policy() {
        return new SandboxPolicy("test.sandbox", true, true, true, true, true,
                1000, 1024 * 1024, 2, 32, 5000, 8192, 4096);
    }

    private static IsolationAttestation attestation(SandboxPolicy policy) {
        return new IsolationAttestation("test.sandbox", "test-1", policy.sha256(),
                true, true, true, true, true,
                "test-container", "a".repeat(64),
                policy.maxCpuMillis(), policy.maxMemoryBytes(), policy.maxProcesses(),
                policy.maxOpenFiles(), policy.maxWritableBytes());
    }

    private static class FakeSession implements SandboxSession {
        private final InputStream protocolOutput;
        private final IsolationAttestation attestation;
        final ByteArrayOutputStream written = new ByteArrayOutputStream();
        final AtomicBoolean killed = new AtomicBoolean();
        final AtomicBoolean closed = new AtomicBoolean();

        private FakeSession(InputStream protocolOutput, IsolationAttestation attestation) {
            this.protocolOutput = protocolOutput;
            this.attestation = attestation;
        }

        @Override public IsolationAttestation attestation() { return attestation; }
        @Override public OutputStream protocolInput() { return written; }
        @Override public InputStream protocolOutput() { return protocolOutput; }
        @Override public InputStream diagnosticOutput() { return new ByteArrayInputStream(new byte[0]); }
        @Override public void requestTermination() { }
        @Override public Optional<SandboxExit> awaitTermination(Duration timeout) {
            return Optional.of(new SandboxExit(0, false, false, false));
        }
        @Override public void kill() throws IOException {
            killed.set(true);
            protocolOutput.close();
        }
        @Override public void close() throws IOException {
            closed.set(true);
            protocolOutput.close();
        }
    }

    private static final class NeverExitSession extends FakeSession {
        private NeverExitSession(InputStream protocolOutput, IsolationAttestation attestation) {
            super(protocolOutput, attestation);
        }
        @Override public Optional<SandboxExit> awaitTermination(Duration timeout) {
            return Optional.empty();
        }
    }

    private static final class BlockingInputStream extends InputStream {
        private final CountDownLatch readStarted = new CountDownLatch(1);
        private final CountDownLatch closed = new CountDownLatch(1);

        @Override public int read() throws IOException {
            readStarted.countDown();
            try {
                closed.await();
                return -1;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("Read interrupted", interrupted);
            }
        }

        @Override public void close() {
            closed.countDown();
        }
    }
}
