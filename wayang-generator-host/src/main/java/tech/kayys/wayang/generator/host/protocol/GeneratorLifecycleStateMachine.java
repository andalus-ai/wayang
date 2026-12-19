package tech.kayys.wayang.generator.host.protocol;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Host-owned lifecycle model for a generator attempt. Generation completion and
 * validation completion are deliberately distinct; only VALIDATED is eligible
 * for a later host-side apply/preview decision.
 */
public final class GeneratorLifecycleStateMachine {
    public enum State {
        AWAITING_HELLO, READY, GENERATING, GENERATED, VALIDATING,
        VALIDATED, CANCEL_REQUESTED, TERMINATED, FAILED
    }

    private State state = State.AWAITING_HELLO;
    private final Set<UUID> transferIds = new HashSet<>();
    private UUID activeTransfer;
    private UUID attemptId;

    public synchronized State state() { return state; }

    public synchronized void acceptHello(UUID correlationId) {
        require(State.AWAITING_HELLO);
        attemptId = Objects.requireNonNull(correlationId, "correlationId");
        state = State.READY;
    }

    public synchronized void startGeneration() {
        require(State.READY);
        state = State.GENERATING;
    }

    public synchronized void beginOutput(UUID transferId) {
        require(State.GENERATING);
        Objects.requireNonNull(transferId, "transferId");
        if (activeTransfer != null || !transferIds.add(transferId)) fail("Concurrent or reused output transfer");
        activeTransfer = transferId;
    }

    public synchronized void endOutput(UUID transferId) {
        require(State.GENERATING);
        if (activeTransfer == null || !activeTransfer.equals(transferId)) fail("Output transfer correlation mismatch");
        activeTransfer = null;
    }

    public synchronized void generationCompleted(UUID correlationId) {
        requireAttempt(correlationId);
        require(State.GENERATING);
        if (activeTransfer != null) fail("Generation completed with an unfinished output transfer");
        state = State.GENERATED;
    }

    public synchronized void startValidation() {
        require(State.GENERATED);
        state = State.VALIDATING;
    }

    public synchronized void validationCompleted(UUID correlationId, LifecyclePayloadCodec.ValidationResult result) {
        requireAttempt(correlationId);
        require(State.VALIDATING);
        Objects.requireNonNull(result, "result");
        state = result.valid() ? State.VALIDATED : State.FAILED;
    }

    public synchronized void requestCancellation() {
        if (state == State.TERMINATED || state == State.FAILED || state == State.VALIDATED) {
            fail("Cancellation is not valid after a terminal lifecycle state");
        }
        state = State.CANCEL_REQUESTED;
    }

    public synchronized void terminated() {
        if (state != State.CANCEL_REQUESTED && state != State.FAILED) {
            fail("Unexpected worker termination");
        }
        state = State.TERMINATED;
    }

    public synchronized void requireValidated() {
        require(State.VALIDATED);
    }

    private void requireAttempt(UUID correlationId) {
        if (attemptId == null || !attemptId.equals(correlationId)) fail("Attempt correlation mismatch");
    }

    private void require(State expected) {
        if (state != expected) fail("Expected " + expected + " but was " + state);
    }

    private void fail(String message) {
        state = State.FAILED;
        throw new IllegalStateException(message);
    }
}
