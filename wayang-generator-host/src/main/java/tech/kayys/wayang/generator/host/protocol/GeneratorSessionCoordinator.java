package tech.kayys.wayang.generator.host.protocol;

import tech.kayys.wayang.generator.host.sandbox.IsolationAttestation;
import tech.kayys.wayang.generator.host.sandbox.SandboxExit;
import tech.kayys.wayang.generator.host.sandbox.SandboxPolicy;
import tech.kayys.wayang.generator.host.sandbox.SandboxSession;
import tech.kayys.wayang.generator.spi.OutputReceipt;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Coordinates one already-launched isolated worker attempt. It does not launch a process,
 * authenticate packages or create the output sink; those remain trusted host responsibilities.
 *
 * <p>Every blocking frame read is deadline-bounded by a daemon reader task. On any unsuccessful
 * path the entire sandbox is killed and the supplied staging resource is closed.</p>
 */
public final class GeneratorSessionCoordinator {
    public record Request(
            UUID attemptId,
            int protocolVersion,
            int maxFrameBytes,
            Duration deadline,
            SandboxPolicy requiredPolicy,
            String providerId,
            String targetId,
            byte[] providerPlan,
            byte[] generationRequest,
            WorkerHandshakeVerifier handshakeVerifier,
            AuthorizedOutputCatalog outputCatalog,
            BoundedOutputTransferReceiver outputReceiver,
            DiagnosticStreamGuard diagnosticGuard,
            Consumer<WorkerPayloadCodec.Diagnostic> diagnosticSink,
            byte[] validationRequest) {
        public Request {
            Objects.requireNonNull(attemptId, "attemptId");
            Objects.requireNonNull(requiredPolicy, "requiredPolicy");
            if (protocolVersion <= 0 || maxFrameBytes <= 0 || maxFrameBytes > requiredPolicy.maxFrameBytes()) {
                throw new IllegalArgumentException("Invalid protocol limits or frame limit exceeds required sandbox policy");
            }
            Objects.requireNonNull(deadline, "deadline");
            if (deadline.isZero() || deadline.isNegative()) throw new IllegalArgumentException("deadline must be positive");
            Objects.requireNonNull(handshakeVerifier, "handshakeVerifier");
            Objects.requireNonNull(outputCatalog, "outputCatalog");
            Objects.requireNonNull(outputReceiver, "outputReceiver");
            Objects.requireNonNull(diagnosticGuard, "diagnosticGuard");
            Objects.requireNonNull(diagnosticSink, "diagnosticSink");
            providerPlan = Objects.requireNonNull(providerPlan, "providerPlan").clone();
            generationRequest = Objects.requireNonNull(generationRequest, "generationRequest").clone();
            validationRequest = Objects.requireNonNull(validationRequest, "validationRequest").clone();
            if (providerPlan.length == 0 || providerPlan.length > HostPayloadCodec.MAX_OPAQUE_DOCUMENT_BYTES
                    || generationRequest.length == 0 || generationRequest.length > HostPayloadCodec.MAX_OPAQUE_DOCUMENT_BYTES
                    || validationRequest.length == 0 || validationRequest.length > LifecyclePayloadCodec.MAX_VALIDATION_REQUEST_BYTES) {
                throw new IllegalArgumentException("Plan, generation and validation payloads must be non-empty and bounded");
            }
            if (providerId == null || !providerId.matches("[a-z][a-z0-9.-]{1,127}")
                    || targetId == null || !targetId.matches("[a-z][a-z0-9.-]{1,127}")) {
                throw new IllegalArgumentException("Provider and target IDs must be stable lowercase identifiers");
            }
        }
        @Override public byte[] providerPlan() { return providerPlan.clone(); }
        @Override public byte[] generationRequest() { return generationRequest.clone(); }
        @Override public byte[] validationRequest() { return validationRequest.clone(); }

        /** Source-compatible constructor; validation still requires an explicit worker response. */
        public Request(UUID attemptId, int protocolVersion, int maxFrameBytes, Duration deadline,
                       SandboxPolicy requiredPolicy, String providerId, String targetId,
                       byte[] providerPlan, byte[] generationRequest,
                       WorkerHandshakeVerifier handshakeVerifier, AuthorizedOutputCatalog outputCatalog,
                       BoundedOutputTransferReceiver outputReceiver, DiagnosticStreamGuard diagnosticGuard,
                       Consumer<WorkerPayloadCodec.Diagnostic> diagnosticSink) {
            this(attemptId, protocolVersion, maxFrameBytes, deadline, requiredPolicy, providerId, targetId,
                    providerPlan, generationRequest, handshakeVerifier, outputCatalog, outputReceiver,
                    diagnosticGuard, diagnosticSink, new byte[]{1});
        }
    }

    public record Result(List<OutputReceipt> outputs, long diagnosticRecordsDropped) {
        public Result { outputs = List.copyOf(outputs); }
    }

    public Result execute(SandboxSession session, Request request, AutoCloseable stagingOnFailure)
            throws IOException, InterruptedException {
        return execute(session, request, stagingOnFailure, CancellationSignal.none(),
                new SandboxCancellationController.Policy(Duration.ZERO, Duration.ZERO));
    }

    /**
     * Executes one attempt while observing a host-owned cancellation signal. The signal is
     * polled while a frame read is pending; cancellation escalates through the sandbox
     * controller, which is responsible for confirming whole-sandbox termination.
     */
    public Result execute(SandboxSession session, Request request, AutoCloseable stagingOnFailure,
                          CancellationSignal cancellation,
                          SandboxCancellationController.Policy cancellationPolicy)
            throws IOException, InterruptedException {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(stagingOnFailure, "stagingOnFailure");
        Objects.requireNonNull(cancellation, "cancellation");
        Objects.requireNonNull(cancellationPolicy, "cancellationPolicy");
        long budgetNanos;
        try {
            budgetNanos = request.deadline().toNanos();
        } catch (ArithmeticException overflow) {
            budgetNanos = Long.MAX_VALUE;
        }
        long now = System.nanoTime();
        long deadlineNanos = budgetNanos == Long.MAX_VALUE || Long.MAX_VALUE - now < budgetNanos
                ? Long.MAX_VALUE : now + budgetNanos;
        ExecutorService reader = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "wayang-generator-protocol-reader");
            thread.setDaemon(true);
            return thread;
        });
        AtomicReference<IOException> diagnosticFailure = new AtomicReference<>();
        Thread diagnosticDrainer = null;
        boolean success = false;
        boolean sessionClosed = false;
        Throwable executionFailure = null;
        GeneratorLifecycleStateMachine lifecycle = new GeneratorLifecycleStateMachine();
        List<OutputReceipt> receipts = new ArrayList<>();
        try {
            IsolationAttestation attestation = session.attestation();
            attestation.requireSatisfies(request.requiredPolicy());
            diagnosticDrainer = startDiagnosticDrainer(session, request.requiredPolicy().maxDiagnosticBytes(),
                    diagnosticFailure);

            OutputStream protocolInput = session.protocolInput();
            InputStream protocolOutput = session.protocolOutput();
            ProtocolStateMachine state = new ProtocolStateMachine();

            ProtocolFrame helloFrame = readFrame(reader, protocolOutput, request, deadlineNanos, cancellation);
            requireAttemptCorrelation(helloFrame, request.attemptId());
            if (helloFrame.type() != ProtocolFrameType.HELLO) {
                throw new IOException("Worker did not begin with HELLO");
            }
            request.handshakeVerifier().verify(WorkerPayloadCodec.decodeHello(helloFrame.payload()));
            state.acceptHello(helloFrame);
            lifecycle.acceptHello(request.attemptId());

            writeFrame(protocolInput, request, ProtocolFrameType.PLAN,
                    HostPayloadCodec.encodePlan(new HostPayloadCodec.Plan(
                            request.providerId(), request.targetId(), request.providerPlan())));
            writeFrame(protocolInput, request, ProtocolFrameType.GENERATE,
                    HostPayloadCodec.encodeGenerate(new HostPayloadCodec.Generate(
                            request.targetId(), request.generationRequest())));
            state.generationStarted();
            lifecycle.startGeneration();

            while (state.state() == ProtocolStateMachine.State.RUNNING) {
                IOException stderrFailure = diagnosticFailure.get();
                if (stderrFailure != null) throw stderrFailure;
                ProtocolFrame frame = readFrame(reader, protocolOutput, request, deadlineNanos, cancellation);
                switch (frame.type()) {
                    case OUTPUT_BEGIN -> {
                        requireTransferPayload(frame);
                        state.acceptOutputBegin(frame);
                        lifecycle.beginOutput(frame.messageId());
                        WorkerPayloadCodec.OutputBegin declaration =
                                WorkerPayloadCodec.decodeOutputBegin(frame.payload());
                        request.outputCatalog().begin(request.outputReceiver(), frame.messageId(), declaration);
                    }
                    case OUTPUT_CHUNK -> {
                        if (frame.payload().length == 0) throw new IOException("Empty output chunk");
                        state.acceptOutputChunk(frame);
                        request.outputReceiver().acceptChunk(frame.messageId(), frame.payload());
                    }
                    case OUTPUT_END -> {
                        requireEmptyPayload(frame, ProtocolFrameType.OUTPUT_END, true);
                        state.acceptOutputEnd(frame);
                        lifecycle.endOutput(frame.messageId());
                        receipts.add(request.outputReceiver().end(frame.messageId()));
                    }
                    case DIAGNOSTIC -> {
                        requireAttemptCorrelation(frame, request.attemptId());
                        state.acceptDiagnostic(frame);
                        request.diagnosticGuard().accept(
                                WorkerPayloadCodec.decodeDiagnostic(frame.payload()), request.diagnosticSink());
                    }
                    case FAILURE -> {
                        requireAttemptCorrelation(frame, request.attemptId());
                        WorkerPayloadCodec.Failure failure = WorkerPayloadCodec.decodeFailure(frame.payload());
                        state.acceptFailure(frame);
                        throw new IOException("Generator worker failed: " + failure.code());
                    }
                    case COMPLETE -> {
                        requireAttemptCorrelation(frame, request.attemptId());
                        requireEmptyPayload(frame, ProtocolFrameType.COMPLETE, false);
                        state.acceptComplete(frame);
                    }
                    default -> throw new IOException("Unexpected worker frame type: " + frame.type());
                }
            }

            state.requireSuccessfulCompletion();
            lifecycle.generationCompleted(request.attemptId());
            lifecycle.startValidation();
            writeFrame(protocolInput, request, ProtocolFrameType.VALIDATE,
                    LifecyclePayloadCodec.encodeValidate(new LifecyclePayloadCodec.Validate(
                            request.targetId(), request.validationRequest())));
            ProtocolFrame validationFrame = readFrame(reader, protocolOutput, request, deadlineNanos, cancellation);
            requireAttemptCorrelation(validationFrame, request.attemptId());
            if (validationFrame.type() != ProtocolFrameType.VALIDATION_RESULT) {
                throw new IOException("Worker did not return VALIDATION_RESULT after VALIDATE");
            }
            LifecyclePayloadCodec.ValidationResult validation =
                    LifecyclePayloadCodec.decodeValidationResult(validationFrame.payload());
            for (LifecyclePayloadCodec.ValidationDiagnostic diagnostic : validation.diagnostics()) {
                request.diagnosticGuard().accept(new WorkerPayloadCodec.Diagnostic(
                        diagnostic.code(), diagnostic.severity() + ": " + diagnostic.message()),
                        request.diagnosticSink());
            }
            lifecycle.validationCompleted(request.attemptId(), validation);
            if (!validation.valid()) {
                throw new IOException("Generator validation rejected the generated output");
            }
            lifecycle.requireValidated();
            Optional<SandboxExit> exit = awaitTermination(session, deadlineNanos, cancellation);
            if (exit.isEmpty() || !exit.get().successful()) {
                throw new IOException("Generator worker did not exit successfully before the deadline");
            }
            long joinMillis = Math.max(1, TimeUnit.NANOSECONDS.toMillis(remainingNanos(deadlineNanos)));
            diagnosticDrainer.join(joinMillis);
            if (diagnosticDrainer.isAlive()) throw new IOException("Worker diagnostic stream did not close before the deadline");
            IOException stderrFailure = diagnosticFailure.get();
            if (stderrFailure != null) throw stderrFailure;
            session.close();
            sessionClosed = true;
            success = true;
            return new Result(receipts, request.diagnosticGuard().droppedCount());
        } catch (TimeoutException timeout) {
            IOException failure = new IOException("Generator worker deadline exceeded", timeout);
            executionFailure = failure;
            throw failure;
        } catch (ExecutionException execution) {
            Throwable cause = execution.getCause();
            IOException failure = cause instanceof IOException io ? io
                    : new IOException("Generator protocol reader failed", cause);
            executionFailure = failure;
            throw failure;
        } catch (IOException | InterruptedException | RuntimeException | Error failure) {
            executionFailure = failure;
            throw failure;
        } finally {
            reader.shutdownNow();
            request.outputReceiver().close();
            IOException cleanupFailure = null;
            if (!success) {
                try {
                    if (cancellation.isCancellationRequested()) {
                        if (lifecycle.state() != GeneratorLifecycleStateMachine.State.FAILED
                                && lifecycle.state() != GeneratorLifecycleStateMachine.State.VALIDATED
                                && lifecycle.state() != GeneratorLifecycleStateMachine.State.TERMINATED) {
                            lifecycle.requestCancellation();
                        }
                        new SandboxCancellationController().cancel(session, request.protocolVersion(),
                                request.maxFrameBytes(), request.attemptId(), "host.cancelled", cancellationPolicy);
                        if (lifecycle.state() == GeneratorLifecycleStateMachine.State.CANCEL_REQUESTED) {
                            lifecycle.terminated();
                        }
                    } else {
                        session.kill();
                    }
                } catch (IOException | InterruptedException killFailure) {
                    cleanupFailure = new IOException(
                            "Failed to confirm whole-sandbox termination after unsuccessful generator attempt",
                            killFailure);
                    if (killFailure instanceof InterruptedException) Thread.currentThread().interrupt();
                }
                try {
                    stagingOnFailure.close();
                } catch (Exception stagingFailure) {
                    IOException wrapped = new IOException(
                            "Failed to discard generator staging; workspace must be quarantined", stagingFailure);
                    if (cleanupFailure == null) cleanupFailure = wrapped;
                    else cleanupFailure.addSuppressed(wrapped);
                }
            }
            try {
                if (!sessionClosed) session.close();
            } catch (IOException closeFailure) {
                if (cleanupFailure == null) cleanupFailure = closeFailure;
                else cleanupFailure.addSuppressed(closeFailure);
            } finally {
                if (diagnosticDrainer != null) diagnosticDrainer.interrupt();
            }
            if (cleanupFailure != null) {
                if (executionFailure != null) executionFailure.addSuppressed(cleanupFailure);
                else throw cleanupFailure;
            }
        }
    }

    private static ProtocolFrame readFrame(ExecutorService reader, InputStream input, Request request,
                                           long deadlineNanos, CancellationSignal cancellation)
            throws IOException, InterruptedException, ExecutionException, TimeoutException {
        if (cancellation.isCancellationRequested()) {
            throw new CancellationException("Generator attempt cancelled by host");
        }
        Future<ProtocolFrame> future = reader.submit(
                () -> FrameCodec.read(input, request.protocolVersion(), request.maxFrameBytes()));
        try {
            while (true) {
                if (cancellation.isCancellationRequested()) {
                    future.cancel(true);
                    throw new CancellationException("Generator attempt cancelled by host");
                }
                long remaining = remainingNanos(deadlineNanos);
                try {
                    return future.get(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(25)),
                            TimeUnit.NANOSECONDS);
                } catch (TimeoutException pollTimeout) {
                    if (remainingNanos(deadlineNanos) <= 0) throw pollTimeout;
                }
            }
        } catch (TimeoutException | InterruptedException | ExecutionException | CancellationException failure) {
            future.cancel(true);
            throw failure;
        }
    }

    private static Optional<SandboxExit> awaitTermination(SandboxSession session, long deadlineNanos,
                                                              CancellationSignal cancellation)
            throws IOException, InterruptedException, TimeoutException {
        while (true) {
            if (cancellation.isCancellationRequested()) {
                throw new CancellationException("Generator attempt cancelled by host");
            }
            long remaining = remainingNanos(deadlineNanos);
            Optional<SandboxExit> exit = session.awaitTermination(Duration.ofNanos(
                    Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(25))));
            if (exit.isPresent()) return exit;
        }
    }

    private static void writeFrame(OutputStream output, Request request, ProtocolFrameType type, byte[] payload)
            throws IOException {
        FrameCodec.write(output, new ProtocolFrame(request.protocolVersion(), type, request.attemptId(), payload),
                request.maxFrameBytes());
    }

    private static void requireAttemptCorrelation(ProtocolFrame frame, UUID attemptId) throws IOException {
        if (!attemptId.equals(frame.messageId())) throw new IOException("Worker frame attempt correlation mismatch");
    }

    private static void requireTransferPayload(ProtocolFrame frame) throws IOException {
        if (frame.payload().length == 0) throw new IOException("Output begin payload is empty");
    }

    private static void requireEmptyPayload(ProtocolFrame frame, ProtocolFrameType type, boolean allowTransferId)
            throws IOException {
        if (frame.type() != type || frame.payload().length != 0) {
            throw new IOException("Invalid " + type + " frame payload");
        }
    }

    private static long remainingNanos(long deadlineNanos) throws TimeoutException {
        long remaining = deadlineNanos - System.nanoTime();
        if (remaining <= 0) throw new TimeoutException("Generator worker deadline exceeded");
        return remaining;
    }

    private static Thread startDiagnosticDrainer(SandboxSession session, int maxBytes,
                                                   AtomicReference<IOException> failure) throws IOException {
        InputStream diagnostics = session.diagnosticOutput();
        Thread thread = new Thread(() -> {
            byte[] buffer = new byte[4096];
            int total = 0;
            try (diagnostics) {
                int read;
                while ((read = diagnostics.read(buffer)) != -1) {
                    total += read;
                    if (total > maxBytes) throw new IOException("Raw worker diagnostic byte limit exceeded");
                }
            } catch (IOException e) {
                failure.compareAndSet(null, e);
            }
        }, "wayang-generator-stderr-drainer");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }
}
