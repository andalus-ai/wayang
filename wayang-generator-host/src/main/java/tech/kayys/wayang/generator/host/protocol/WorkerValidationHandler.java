package tech.kayys.wayang.generator.host.protocol;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Objects;
import java.util.UUID;

/**
 * Worker-side implementation of the v1 VALIDATE exchange.
 *
 * <p>This is a protocol adapter, not a trusted validator or a worker process launcher.
 * The supplied handler must validate only the host-selected target and request; the host
 * must independently validate staged bytes before preview or apply.</p>
 */
public final class WorkerValidationHandler {
    @FunctionalInterface
    public interface Validator {
        LifecyclePayloadCodec.ValidationResult validate(LifecyclePayloadCodec.Validate request)
                throws IOException;
    }

    private WorkerValidationHandler() {
    }

    /**
     * Validates one host VALIDATE frame and writes exactly one correlated VALIDATION_RESULT.
     * No response is emitted for malformed, mis-correlated or wrong-target requests.
     */
    public static LifecyclePayloadCodec.ValidationResult handle(
            ProtocolFrame requestFrame,
            UUID expectedAttemptId,
            int expectedProtocolVersion,
            int maxFrameBytes,
            String expectedTargetId,
            Validator validator,
            OutputStream protocolOutput) throws IOException {
        Objects.requireNonNull(requestFrame, "requestFrame");
        Objects.requireNonNull(expectedAttemptId, "expectedAttemptId");
        Objects.requireNonNull(expectedTargetId, "expectedTargetId");
        Objects.requireNonNull(validator, "validator");
        Objects.requireNonNull(protocolOutput, "protocolOutput");
        if (expectedProtocolVersion <= 0 || maxFrameBytes <= 0) {
            throw new IllegalArgumentException("Protocol limits must be positive");
        }
        if (requestFrame.version() != expectedProtocolVersion) {
            throw new IOException("Unexpected protocol version on VALIDATE request");
        }
        if (requestFrame.type() != ProtocolFrameType.VALIDATE) {
            throw new IOException("Expected VALIDATE request");
        }
        if (!expectedAttemptId.equals(requestFrame.messageId())) {
            throw new IOException("VALIDATE attempt correlation mismatch");
        }

        final LifecyclePayloadCodec.Validate request;
        try {
            request = LifecyclePayloadCodec.decodeValidate(requestFrame.payload());
        } catch (IllegalArgumentException malformed) {
            throw new IOException("Malformed VALIDATE payload", malformed);
        }
        if (!expectedTargetId.equals(request.targetId())) {
            throw new IOException("VALIDATE target does not match the worker's selected target");
        }

        LifecyclePayloadCodec.ValidationResult result = Objects.requireNonNull(
                validator.validate(request), "validator result");
        final byte[] payload;
        try {
            payload = LifecyclePayloadCodec.encodeValidationResult(result);
        } catch (IllegalArgumentException invalidResult) {
            throw new IOException("Validator returned an invalid result", invalidResult);
        }
        try {
            FrameCodec.write(protocolOutput, new ProtocolFrame(expectedProtocolVersion,
                    ProtocolFrameType.VALIDATION_RESULT, expectedAttemptId, payload), maxFrameBytes);
        } catch (IllegalArgumentException invalidFrame) {
            throw new IOException("Validation result cannot be encoded within protocol limits", invalidFrame);
        }
        return result;
    }
}
