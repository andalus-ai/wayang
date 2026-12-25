package tech.kayys.wayang.generator.host.protocol;

import tech.kayys.wayang.generator.host.sandbox.SandboxSession;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Bounded cancellation escalation for one complete sandbox. A cooperative CANCEL
 * is advisory; termination is confirmed only by the sandbox adapter.
 */
public final class SandboxCancellationController {
    public enum Outcome { COOPERATIVE_EXIT, GRACEFUL_EXIT, FORCE_KILLED }

    public record Policy(Duration cooperativeGrace, Duration terminationGrace) {
        public Policy {
            requireGrace(cooperativeGrace, "cooperativeGrace");
            requireGrace(terminationGrace, "terminationGrace");
        }

        private static void requireGrace(Duration value, String name) {
            Objects.requireNonNull(value, name);
            if (value.isNegative() || value.compareTo(Duration.ofSeconds(60)) > 0) {
                throw new IllegalArgumentException(name + " must be between zero and 60 seconds");
            }
        }
    }

    public Outcome cancel(SandboxSession session, int protocolVersion, int maxFrameBytes,
                          UUID attemptId, String reasonCode, Policy policy)
            throws IOException, InterruptedException {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(attemptId, "attemptId");
        Objects.requireNonNull(policy, "policy");
        if (protocolVersion <= 0 || maxFrameBytes <= 0) {
            throw new IllegalArgumentException("Protocol limits must be positive");
        }

        IOException cooperativeFailure = null;
        try {
            byte[] payload = LifecyclePayloadCodec.encodeCancel(new LifecyclePayloadCodec.Cancel(
                    reasonCode, policy.cooperativeGrace().toMillis()));
            FrameCodec.write(session.protocolInput(), new ProtocolFrame(protocolVersion,
                    ProtocolFrameType.CANCEL, attemptId, payload), maxFrameBytes);
        } catch (IOException failure) {
            cooperativeFailure = failure;
        }

        Optional<?> cooperativeExit;
        try {
            cooperativeExit = session.awaitTermination(policy.cooperativeGrace());
        } catch (IOException | InterruptedException failure) {
            if (cooperativeFailure != null) failure.addSuppressed(cooperativeFailure);
            throw failure;
        }
        if (cooperativeExit.isPresent()) return Outcome.COOPERATIVE_EXIT;

        IOException terminationFailure = null;
        try {
            session.requestTermination();
        } catch (IOException failure) {
            terminationFailure = failure;
        }

        Optional<?> gracefulExit;
        try {
            gracefulExit = session.awaitTermination(policy.terminationGrace());
        } catch (IOException | InterruptedException failure) {
            if (terminationFailure != null) failure.addSuppressed(terminationFailure);
            if (cooperativeFailure != null) failure.addSuppressed(cooperativeFailure);
            throw failure;
        }
        if (gracefulExit.isPresent()) {
            if (terminationFailure != null) throw terminationFailure;
            if (cooperativeFailure != null) throw cooperativeFailure;
            return Outcome.GRACEFUL_EXIT;
        }

        try {
            session.kill();
        } catch (IOException killFailure) {
            if (terminationFailure != null) killFailure.addSuppressed(terminationFailure);
            if (cooperativeFailure != null) killFailure.addSuppressed(cooperativeFailure);
            throw new IOException("Unable to confirm whole-sandbox termination after cancellation", killFailure);
        }
        if (terminationFailure != null) throw terminationFailure;
        if (cooperativeFailure != null) throw cooperativeFailure;
        return Outcome.FORCE_KILLED;
    }
}
