package tech.kayys.wayang.generator.host.protocol;

import org.junit.jupiter.api.Test;
import tech.kayys.wayang.generator.host.sandbox.*;
import tech.kayys.wayang.generator.spi.OutputReceipt;
import tech.kayys.wayang.generator.spi.PlannedOutput;

import java.io.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class GeneratorSessionCoordinatorTest {
    @Test
    void completesOnlyAfterVerifiedHandshakeAndAuthorizedOutput() throws Exception {
        UUID attempt = UUID.randomUUID();
        UUID transfer = UUID.randomUUID();
        PlannedOutput planned = new PlannedOutput("src/Main.java", "source.java",
                PlannedOutput.Ownership.GENERATED, PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED);
        byte[] frames = frames(
                frame(ProtocolFrameType.HELLO, attempt,
                        WorkerPayloadCodec.encodeHello(new WorkerPayloadCodec.Hello("tech.kayys.quarkus", "1.2.0"))),
                frame(ProtocolFrameType.OUTPUT_BEGIN, transfer,
                        WorkerPayloadCodec.encodeOutputBegin(new WorkerPayloadCodec.OutputBegin("src/Main.java", "source.java"))),
                frame(ProtocolFrameType.OUTPUT_CHUNK, transfer, "class Main {}".getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                frame(ProtocolFrameType.OUTPUT_END, transfer, new byte[0]),
                frame(ProtocolFrameType.COMPLETE, attempt, new byte[0]),
                frame(ProtocolFrameType.VALIDATION_RESULT, attempt,
                        LifecyclePayloadCodec.encodeValidationResult(
                                new LifecyclePayloadCodec.ValidationResult(true, List.of()))));

        SandboxPolicy policy = policy();
        FakeSession session = new FakeSession(frames, attestation(policy));
        BoundedOutputTransferReceiver receiver = new BoundedOutputTransferReceiver((output, input) -> {
            byte[] bytes = input.readAllBytes();
            String digest = sha256Hex(bytes);
            return new OutputReceipt(output.relativePath(), output.artifactKind(), digest, bytes.length);
        }, new BoundedOutputTransferReceiver.Limits(1024, 2048, 10));
        GeneratorSessionCoordinator.Request request = request(attempt, policy, planned, receiver);
        AtomicBoolean stagingClosed = new AtomicBoolean();

        GeneratorSessionCoordinator.Result result = new GeneratorSessionCoordinator()
                .execute(session, request, () -> stagingClosed.set(true));

        assertEquals(1, result.outputs().size());
        assertFalse(stagingClosed.get());
        assertFalse(session.killed.get());
        assertTrue(session.closed.get());
        ByteArrayInputStream commands = new ByteArrayInputStream(session.written.toByteArray());
        assertEquals(ProtocolFrameType.PLAN, FrameCodec.read(commands, 1, 8192).type());
        assertEquals(ProtocolFrameType.GENERATE, FrameCodec.read(commands, 1, 8192).type());
        assertEquals(ProtocolFrameType.VALIDATE, FrameCodec.read(commands, 1, 8192).type());
    }

    @Test
    void handshakeMismatchKillsWorkerAndDiscardsStaging() throws Exception {
        UUID attempt = UUID.randomUUID();
        byte[] frames = frames(frame(ProtocolFrameType.HELLO, attempt,
                WorkerPayloadCodec.encodeHello(new WorkerPayloadCodec.Hello("tech.kayys.attacker", "1.2.0"))));
        SandboxPolicy policy = policy();
        FakeSession session = new FakeSession(frames, attestation(policy));
        PlannedOutput planned = new PlannedOutput("src/Main.java", "source.java",
                PlannedOutput.Ownership.GENERATED, PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED);
        BoundedOutputTransferReceiver receiver = new BoundedOutputTransferReceiver(
                (output, input) -> fail("No output should be written"),
                new BoundedOutputTransferReceiver.Limits(1024, 2048, 10));
        AtomicBoolean stagingClosed = new AtomicBoolean();

        assertThrows(SecurityException.class, () -> new GeneratorSessionCoordinator()
                .execute(session, request(attempt, policy, planned, receiver), () -> stagingClosed.set(true)));
        assertTrue(session.killed.get());
        assertTrue(stagingClosed.get());
        assertTrue(session.closed.get());
    }

    @Test
    void invalidValidationDiscardsStagingAndNeverReturnsReceipts() throws Exception {
        UUID attempt = UUID.randomUUID();
        byte[] frames = frames(
                frame(ProtocolFrameType.HELLO, attempt,
                        WorkerPayloadCodec.encodeHello(new WorkerPayloadCodec.Hello("tech.kayys.quarkus", "1.2.0"))),
                frame(ProtocolFrameType.COMPLETE, attempt, new byte[0]),
                frame(ProtocolFrameType.VALIDATION_RESULT, attempt,
                        LifecyclePayloadCodec.encodeValidationResult(
                                new LifecyclePayloadCodec.ValidationResult(false, List.of(
                                        new LifecyclePayloadCodec.ValidationDiagnostic(
                                                "error", "source.invalid", "Generated source is invalid"))))));
        SandboxPolicy policy = policy();
        FakeSession session = new FakeSession(frames, attestation(policy));
        PlannedOutput planned = new PlannedOutput("src/Main.java", "source.java",
                PlannedOutput.Ownership.GENERATED, PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED);
        BoundedOutputTransferReceiver receiver = new BoundedOutputTransferReceiver(
                (output, input) -> fail("No output should be written"),
                new BoundedOutputTransferReceiver.Limits(1024, 2048, 10));
        AtomicBoolean stagingClosed = new AtomicBoolean();

        IOException failure = assertThrows(IOException.class, () -> new GeneratorSessionCoordinator()
                .execute(session, request(attempt, policy, planned, receiver), () -> stagingClosed.set(true)));

        assertNull(failure.getCause());
        assertEquals("Generator validation rejected the generated output", failure.getMessage());
        assertTrue(session.killed.get());
        assertTrue(stagingClosed.get());
        assertTrue(session.closed.get());
    }

    private static String sha256(byte[] bytes) throws IOException {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException unavailable) {
            throw new IOException("SHA-256 is unavailable in the test runtime", unavailable);
        }
    }

    private static GeneratorSessionCoordinator.Request request(UUID attempt, SandboxPolicy policy,
                                                                 PlannedOutput planned,
                                                                 BoundedOutputTransferReceiver receiver) {
        return new GeneratorSessionCoordinator.Request(attempt, 1, 8192, Duration.ofSeconds(5), policy,
                "tech.kayys.quarkus", "java.service", new byte[]{1}, new byte[]{2},
                new WorkerHandshakeVerifier("tech.kayys.quarkus", "1.2.0"::equals),
                new AuthorizedOutputCatalog(List.of(planned)), receiver,
                new DiagnosticStreamGuard(new DiagnosticStreamGuard.Limits(10, 4096, 1024)), ignored -> { });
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

    private static ProtocolFrame frame(ProtocolFrameType type, UUID id, byte[] payload) {
        return new ProtocolFrame(1, type, id, payload);
    }

    /** SHA-256 is mandatory on every JVM; OutputSink.write may only throw IOException. */
    private static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is not available", missing);
        }
    }

    private static byte[] frames(ProtocolFrame... frames) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (ProtocolFrame frame : frames) FrameCodec.write(out, frame, 8192);
        return out.toByteArray();
    }

    private static final class FakeSession implements SandboxSession {
        private final InputStream protocolOutput;
        private final IsolationAttestation attestation;
        private final ByteArrayOutputStream written = new ByteArrayOutputStream();
        private final AtomicBoolean killed = new AtomicBoolean();
        private final AtomicBoolean closed = new AtomicBoolean();

        private FakeSession(byte[] input, IsolationAttestation attestation) {
            this(new ByteArrayInputStream(input), attestation);
        }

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
        @Override public void kill() { killed.set(true); }
        @Override public void close() { closed.set(true); }
    }
}
