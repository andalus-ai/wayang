package tech.kayys.wayang.generator.host.protocol;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class WorkerValidationHandlerTest {
    private static final int VERSION = 1;
    private static final int MAX_FRAME_BYTES = 2 * 1024 * 1024;
    private static final String TARGET = "java.service";

    @Test
    void handlesCorrelatedValidationAndReturnsTheSameResult() throws Exception {
        UUID attempt = UUID.randomUUID();
        var request = new LifecyclePayloadCodec.Validate(TARGET, new byte[]{4, 5, 6});
        ProtocolFrame frame = new ProtocolFrame(VERSION, ProtocolFrameType.VALIDATE, attempt,
                LifecyclePayloadCodec.encodeValidate(request));
        var expected = new LifecyclePayloadCodec.ValidationResult(true, List.of(
                new LifecyclePayloadCodec.ValidationDiagnostic("warning", "source.deprecated", "Legacy API")));
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        AtomicBoolean invoked = new AtomicBoolean();

        var returned = WorkerValidationHandler.handle(frame, attempt, VERSION, MAX_FRAME_BYTES,
                TARGET, decoded -> {
                    invoked.set(true);
                    assertEquals(request.targetId(), decoded.targetId());
                    assertArrayEquals(request.validationRequest(), decoded.validationRequest());
                    return expected;
                }, wire);

        ProtocolFrame response = FrameCodec.read(new ByteArrayInputStream(wire.toByteArray()),
                VERSION, MAX_FRAME_BYTES);
        assertTrue(invoked.get());
        assertEquals(expected, returned);
        assertEquals(ProtocolFrameType.VALIDATION_RESULT, response.type());
        assertEquals(attempt, response.messageId());
        assertEquals(expected, LifecyclePayloadCodec.decodeValidationResult(response.payload()));
    }

    @Test
    void returnsInvalidValidationAsAProtocolResultRatherThanTreatingItAsTransportFailure() throws Exception {
        UUID attempt = UUID.randomUUID();
        var invalid = new LifecyclePayloadCodec.ValidationResult(false, List.of(
                new LifecyclePayloadCodec.ValidationDiagnostic("error", "source.invalid", "Compilation failed")));
        ByteArrayOutputStream wire = new ByteArrayOutputStream();

        WorkerValidationHandler.handle(new ProtocolFrame(VERSION, ProtocolFrameType.VALIDATE, attempt,
                        LifecyclePayloadCodec.encodeValidate(new LifecyclePayloadCodec.Validate(TARGET, new byte[]{1}))),
                attempt, VERSION, MAX_FRAME_BYTES, TARGET, ignored -> invalid, wire);

        var response = FrameCodec.read(new ByteArrayInputStream(wire.toByteArray()), VERSION, MAX_FRAME_BYTES);
        assertFalse(LifecyclePayloadCodec.decodeValidationResult(response.payload()).valid());
    }

    @Test
    void rejectsWrongFrameAndAttemptBeforeCallingValidator() {
        UUID attempt = UUID.randomUUID();
        AtomicBoolean invoked = new AtomicBoolean();
        var validator = (WorkerValidationHandler.Validator) request -> {
            invoked.set(true);
            return new LifecyclePayloadCodec.ValidationResult(true, List.of());
        };
        byte[] payload = LifecyclePayloadCodec.encodeValidate(new LifecyclePayloadCodec.Validate(TARGET, new byte[]{1}));

        assertThrows(IOException.class, () -> WorkerValidationHandler.handle(
                new ProtocolFrame(VERSION, ProtocolFrameType.GENERATE, attempt, payload), attempt,
                VERSION, MAX_FRAME_BYTES, TARGET, validator, new ByteArrayOutputStream()));
        assertThrows(IOException.class, () -> WorkerValidationHandler.handle(
                new ProtocolFrame(VERSION, ProtocolFrameType.VALIDATE, UUID.randomUUID(), payload), attempt,
                VERSION, MAX_FRAME_BYTES, TARGET, validator, new ByteArrayOutputStream()));
        assertFalse(invoked.get());
    }

    @Test
    void rejectsWrongTargetMalformedPayloadAndVersionWithoutWritingAResponse() {
        UUID attempt = UUID.randomUUID();
        AtomicBoolean invoked = new AtomicBoolean();
        var validator = (WorkerValidationHandler.Validator) request -> {
            invoked.set(true);
            return new LifecyclePayloadCodec.ValidationResult(true, List.of());
        };
        ByteArrayOutputStream wire = new ByteArrayOutputStream();

        assertThrows(IOException.class, () -> WorkerValidationHandler.handle(
                new ProtocolFrame(VERSION, ProtocolFrameType.VALIDATE, attempt,
                        LifecyclePayloadCodec.encodeValidate(new LifecyclePayloadCodec.Validate("node.python", new byte[]{1}))),
                attempt, VERSION, MAX_FRAME_BYTES, TARGET, validator, wire));
        assertThrows(IOException.class, () -> WorkerValidationHandler.handle(
                new ProtocolFrame(VERSION, ProtocolFrameType.VALIDATE, attempt, new byte[]{1, 2}),
                attempt, VERSION, MAX_FRAME_BYTES, TARGET, validator, wire));
        assertThrows(IOException.class, () -> WorkerValidationHandler.handle(
                new ProtocolFrame(2, ProtocolFrameType.VALIDATE, attempt,
                        LifecyclePayloadCodec.encodeValidate(new LifecyclePayloadCodec.Validate(TARGET, new byte[]{1}))),
                attempt, VERSION, MAX_FRAME_BYTES, TARGET, validator, wire));
        assertFalse(invoked.get());
        assertEquals(0, wire.size());
    }

    @Test
    void rejectsOversizedResponseBeforeWritingPartialFrame() {
        UUID attempt = UUID.randomUUID();
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        var large = new LifecyclePayloadCodec.ValidationResult(true, List.of(
                new LifecyclePayloadCodec.ValidationDiagnostic("warning", "source.warning", "x".repeat(2000))));
        var request = new ProtocolFrame(VERSION, ProtocolFrameType.VALIDATE, attempt,
                LifecyclePayloadCodec.encodeValidate(new LifecyclePayloadCodec.Validate(TARGET, new byte[]{1})));

        assertThrows(IOException.class, () -> WorkerValidationHandler.handle(request, attempt, VERSION,
                64, TARGET, ignored -> large, wire));
        assertEquals(0, wire.size());
    }
}
