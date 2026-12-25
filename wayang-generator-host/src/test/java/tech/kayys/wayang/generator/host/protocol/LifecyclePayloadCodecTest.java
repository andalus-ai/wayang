package tech.kayys.wayang.generator.host.protocol;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LifecyclePayloadCodecTest {
    @Test
    void validatePayloadRoundTripsDefensively() {
        byte[] request = {1, 2, 3};
        var value = new LifecyclePayloadCodec.Validate("java.service", request);
        byte[] encoded = LifecyclePayloadCodec.encodeValidate(value);
        request[0] = 9;
        byte[] decoded = LifecyclePayloadCodec.decodeValidate(encoded).validationRequest();
        assertArrayEquals(new byte[]{1, 2, 3}, decoded);
        decoded[0] = 8;
        assertArrayEquals(new byte[]{1, 2, 3},
                LifecyclePayloadCodec.decodeValidate(encoded).validationRequest());
    }

    @Test
    void cancelPayloadIsBoundedAndDoesNotCarryArbitraryCommands() {
        var cancel = new LifecyclePayloadCodec.Cancel("host.shutdown", 5_000);
        assertEquals(cancel, LifecyclePayloadCodec.decodeCancel(LifecyclePayloadCodec.encodeCancel(cancel)));
        assertThrows(IllegalArgumentException.class,
                () -> new LifecyclePayloadCodec.Cancel("host.shutdown", -1));
        assertThrows(IllegalArgumentException.class,
                () -> new LifecyclePayloadCodec.Cancel("host.shutdown", 60_001));
    }

    @Test
    void validationResultRoundTripsAndRejectsInconsistentValidity() {
        var result = new LifecyclePayloadCodec.ValidationResult(false, List.of(
                new LifecyclePayloadCodec.ValidationDiagnostic("error", "model.invalid", "Missing required input"),
                new LifecyclePayloadCodec.ValidationDiagnostic("warning", "model.deprecated", "Legacy field")));
        assertEquals(result, LifecyclePayloadCodec.decodeValidationResult(
                LifecyclePayloadCodec.encodeValidationResult(result)));
        assertThrows(IllegalArgumentException.class, () -> new LifecyclePayloadCodec.ValidationResult(true,
                List.of(new LifecyclePayloadCodec.ValidationDiagnostic("error", "model.invalid", "Invalid"))));
    }

    @Test
    void rejectsUnknownVersionTrailingBytesTruncationAndExcessDiagnostics() {
        byte[] valid = LifecyclePayloadCodec.encodeCancel(new LifecyclePayloadCodec.Cancel("user.request", 100));
        byte[] unsupported = valid.clone();
        unsupported[0] = 2;
        assertThrows(IllegalArgumentException.class, () -> LifecyclePayloadCodec.decodeCancel(unsupported));
        assertThrows(IllegalArgumentException.class,
                () -> LifecyclePayloadCodec.decodeCancel(java.util.Arrays.copyOf(valid, valid.length + 1)));
        assertThrows(IllegalArgumentException.class,
                () -> LifecyclePayloadCodec.decodeCancel(java.util.Arrays.copyOf(valid, valid.length - 1)));
        var diagnostics = java.util.stream.IntStream.range(0, 129)
                .mapToObj(i -> new LifecyclePayloadCodec.ValidationDiagnostic("info", "model.info", "ok"))
                .toList();
        assertThrows(IllegalArgumentException.class,
                () -> new LifecyclePayloadCodec.ValidationResult(true, diagnostics));
    }

    @Test
    void rejectsOversizedValidationDocumentAndMalformedUtf8() {
        assertThrows(IllegalArgumentException.class, () -> new LifecyclePayloadCodec.Validate(
                "java.service", new byte[LifecyclePayloadCodec.MAX_VALIDATION_REQUEST_BYTES + 1]));
        byte[] malformed = {1, 0, 2, (byte) 0xC3, 0, 0, 0, 1, 1};
        assertThrows(IllegalArgumentException.class, () -> LifecyclePayloadCodec.decodeValidate(malformed));
    }
}
