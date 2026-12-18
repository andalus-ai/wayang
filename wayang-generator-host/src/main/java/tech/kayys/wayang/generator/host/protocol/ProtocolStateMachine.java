package tech.kayys.wayang.generator.host.protocol;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Host-side worker conversation state machine.
 *
 * <p>Payload decoding is deliberately outside this class. Callers must decode and
 * validate a frame's typed payload before invoking the corresponding transition.
 * This class enforces ordering, correlation and terminal-state rules independently
 * of any JSON or binary payload representation.</p>
 */
public final class ProtocolStateMachine {
    public enum State { AWAITING_HELLO, READY, RUNNING, COMPLETED, FAILED }

    private State state = State.AWAITING_HELLO;
    private UUID activeTransfer;
    private final Set<UUID> completedTransfers = new HashSet<>();
    private int completedOutputCount;

    public synchronized State state() {
        return state;
    }

    public synchronized int completedOutputCount() {
        return completedOutputCount;
    }

    public synchronized void acceptHello(ProtocolFrame frame) {
        requireType(frame, ProtocolFrameType.HELLO);
        requireState(State.AWAITING_HELLO);
        state = State.READY;
    }

    /** Called only after the host has successfully written PLAN and GENERATE. */
    public synchronized void generationStarted() {
        requireState(State.READY);
        state = State.RUNNING;
    }

    public synchronized void acceptOutputBegin(ProtocolFrame frame) {
        requireType(frame, ProtocolFrameType.OUTPUT_BEGIN);
        requireState(State.RUNNING);
        if (activeTransfer != null) fail("An output transfer is already active");
        if (completedTransfers.contains(frame.messageId())) fail("Output transfer ID was reused");
        activeTransfer = frame.messageId();
    }

    public synchronized void acceptOutputChunk(ProtocolFrame frame) {
        requireType(frame, ProtocolFrameType.OUTPUT_CHUNK);
        requireState(State.RUNNING);
        requireActiveTransfer(frame.messageId());
    }

    public synchronized void acceptOutputEnd(ProtocolFrame frame) {
        requireType(frame, ProtocolFrameType.OUTPUT_END);
        requireState(State.RUNNING);
        requireActiveTransfer(frame.messageId());
        completedTransfers.add(activeTransfer);
        activeTransfer = null;
        completedOutputCount++;
    }

    public synchronized void acceptDiagnostic(ProtocolFrame frame) {
        requireType(frame, ProtocolFrameType.DIAGNOSTIC);
        requireState(State.RUNNING);
        if (activeTransfer != null && frame.messageId().equals(activeTransfer)) {
            fail("Diagnostic frame cannot reuse an active output transfer ID");
        }
    }

    public synchronized void acceptComplete(ProtocolFrame frame) {
        requireType(frame, ProtocolFrameType.COMPLETE);
        requireState(State.RUNNING);
        if (activeTransfer != null) fail("Worker completed with an unfinished output transfer");
        state = State.COMPLETED;
    }

    public synchronized void acceptFailure(ProtocolFrame frame) {
        requireType(frame, ProtocolFrameType.FAILURE);
        if (state == State.COMPLETED || state == State.FAILED) fail("Worker sent a frame after terminal state");
        state = State.FAILED;
        activeTransfer = null;
    }

    public synchronized void requireSuccessfulCompletion() {
        if (state != State.COMPLETED) {
            throw new IllegalStateException("Worker protocol did not complete successfully: " + state);
        }
        if (activeTransfer != null) {
            throw new IllegalStateException("Worker protocol ended with an active output transfer");
        }
    }

    private void requireActiveTransfer(UUID id) {
        if (activeTransfer == null || !activeTransfer.equals(id)) {
            fail("Output frame does not match the active transfer");
        }
    }

    private void requireState(State expected) {
        if (state != expected) fail("Invalid protocol transition from " + state + "; expected " + expected);
    }

    private static void requireType(ProtocolFrame frame, ProtocolFrameType expected) {
        Objects.requireNonNull(frame, "frame");
        if (frame.type() != expected) {
            throw new IllegalArgumentException("Expected " + expected + " but received " + frame.type());
        }
    }

    private void fail(String message) {
        state = State.FAILED;
        activeTransfer = null;
        throw new IllegalStateException(message);
    }
}
