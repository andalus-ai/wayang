package tech.kayys.wayang.generator.host.protocol;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Strict v1 payloads for the worker lifecycle boundary. Frame direction determines
 * whether a payload is VALIDATE, CANCEL or VALIDATION_RESULT; payloads remain opaque
 * to the outer frame codec.
 */
public final class LifecyclePayloadCodec {
    public static final int VERSION = 1;
    public static final int MAX_FIELD_BYTES = 4096;
    public static final int MAX_VALIDATION_REQUEST_BYTES = 1024 * 1024;
    public static final int MAX_VALIDATION_DIAGNOSTICS = 128;
    public static final long MAX_CANCEL_GRACE_MILLIS = 60_000;

    public record Validate(String targetId, byte[] validationRequest) {
        public Validate {
            requireIdentifier(targetId, "targetId");
            validationRequest = copyDocument(validationRequest, "validationRequest");
        }
        @Override public byte[] validationRequest() { return validationRequest.clone(); }
    }

    public record Cancel(String reasonCode, long graceMillis) {
        public Cancel {
            requireIdentifier(reasonCode, "reasonCode");
            if (graceMillis < 0 || graceMillis > MAX_CANCEL_GRACE_MILLIS) {
                throw new IllegalArgumentException("Cancellation grace must be between 0 and 60000 ms");
            }
        }
    }

    public record ValidationDiagnostic(String severity, String code, String message) {
        public ValidationDiagnostic {
            if (!List.of("info", "warning", "error").contains(severity)) {
                throw new IllegalArgumentException("Validation diagnostic severity must be info, warning or error");
            }
            requireIdentifier(code, "code");
            requireText(message, "message");
        }
    }

    public record ValidationResult(boolean valid, List<ValidationDiagnostic> diagnostics) {
        public ValidationResult {
            diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
            if (diagnostics.size() > MAX_VALIDATION_DIAGNOSTICS) {
                throw new IllegalArgumentException("Too many validation diagnostics");
            }
            if (valid && diagnostics.stream().anyMatch(d -> d.severity().equals("error"))) {
                throw new IllegalArgumentException("A valid result cannot contain error diagnostics");
            }
        }
    }

    private LifecyclePayloadCodec() { }

    public static byte[] encodeValidate(Validate value) {
        Objects.requireNonNull(value, "value");
        return encode(out -> {
            writeString(out, value.targetId());
            writeDocument(out, value.validationRequest());
        });
    }

    public static Validate decodeValidate(byte[] payload) {
        return decode(payload, in -> new Validate(readString(in), readDocument(in)));
    }

    public static byte[] encodeCancel(Cancel value) {
        Objects.requireNonNull(value, "value");
        return encode(out -> {
            writeString(out, value.reasonCode());
            out.writeLong(value.graceMillis());
        });
    }

    public static Cancel decodeCancel(byte[] payload) {
        return decode(payload, in -> new Cancel(readString(in), in.readLong()));
    }

    public static byte[] encodeValidationResult(ValidationResult value) {
        Objects.requireNonNull(value, "value");
        return encode(out -> {
            out.writeBoolean(value.valid());
            out.writeShort(value.diagnostics().size());
            for (ValidationDiagnostic diagnostic : value.diagnostics()) {
                writeString(out, diagnostic.severity());
                writeString(out, diagnostic.code());
                writeString(out, diagnostic.message());
            }
        });
    }

    public static ValidationResult decodeValidationResult(byte[] payload) {
        return decode(payload, in -> {
            boolean valid = in.readBoolean();
            int count = in.readUnsignedShort();
            if (count > MAX_VALIDATION_DIAGNOSTICS) {
                throw new IllegalArgumentException("Too many validation diagnostics");
            }
            List<ValidationDiagnostic> diagnostics = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                diagnostics.add(new ValidationDiagnostic(readString(in), readString(in), readString(in)));
            }
            return new ValidationResult(valid, diagnostics);
        });
    }

    private static byte[] encode(Writer writer) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeByte(VERSION);
            writer.write(out);
            out.flush();
            return bytes.toByteArray();
        } catch (IOException impossible) {
            throw new IllegalStateException("In-memory lifecycle payload encoding failed", impossible);
        }
    }

    private static <T> T decode(byte[] payload, Reader<T> reader) {
        Objects.requireNonNull(payload, "payload");
        int maxPayload = MAX_VALIDATION_REQUEST_BYTES + MAX_VALIDATION_DIAGNOSTICS * (3 * (MAX_FIELD_BYTES + 2)) + 16;
        if (payload.length == 0 || payload.length > maxPayload) {
            throw new IllegalArgumentException("Lifecycle payload length is outside the permitted range");
        }
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload));
            if (in.readUnsignedByte() != VERSION) {
                throw new IllegalArgumentException("Unsupported lifecycle payload version");
            }
            T value = reader.read(in);
            if (in.available() != 0) throw new IllegalArgumentException("Trailing bytes in lifecycle payload");
            return value;
        } catch (EOFException e) {
            throw new IllegalArgumentException("Truncated lifecycle payload", e);
        } catch (IOException e) {
            throw new IllegalArgumentException("Malformed lifecycle payload", e);
        }
    }

    private static void writeDocument(DataOutputStream out, byte[] document) throws IOException {
        out.writeInt(document.length);
        out.write(document);
    }

    private static byte[] readDocument(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length <= 0 || length > MAX_VALIDATION_REQUEST_BYTES) {
            throw new IllegalArgumentException("Validation request size is outside the permitted range");
        }
        byte[] bytes = in.readNBytes(length);
        if (bytes.length != length) throw new EOFException("Truncated validation request");
        return bytes;
    }

    private static byte[] copyDocument(byte[] value, String name) {
        Objects.requireNonNull(value, name);
        if (value.length == 0 || value.length > MAX_VALIDATION_REQUEST_BYTES) {
            throw new IllegalArgumentException(name + " must be non-empty and at most 1 MiB");
        }
        return value.clone();
    }

    private static void writeString(DataOutputStream out, String value) throws IOException {
        final byte[] bytes;
        try {
            ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .encode(java.nio.CharBuffer.wrap(Objects.requireNonNull(value, "value")));
            bytes = new byte[encoded.remaining()];
            encoded.get(bytes);
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("Invalid Unicode in lifecycle payload", e);
        }
        if (bytes.length == 0 || bytes.length > MAX_FIELD_BYTES) {
            throw new IllegalArgumentException("Lifecycle field length is outside the permitted range");
        }
        out.writeShort(bytes.length);
        out.write(bytes);
    }

    private static String readString(DataInputStream in) throws IOException {
        int length = in.readUnsignedShort();
        if (length == 0 || length > MAX_FIELD_BYTES) {
            throw new IllegalArgumentException("Invalid lifecycle field length");
        }
        byte[] bytes = in.readNBytes(length);
        if (bytes.length != length) throw new EOFException("Truncated lifecycle field");
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("Invalid UTF-8 in lifecycle payload", e);
        }
    }

    private static void requireIdentifier(String value, String name) {
        if (value == null || !value.matches("[a-z][a-z0-9.-]{1,127}")) {
            throw new IllegalArgumentException(name + " must be a lowercase stable identifier");
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank() || value.length() > MAX_FIELD_BYTES) {
            throw new IllegalArgumentException(name + " must be nonblank and bounded");
        }
    }

    @FunctionalInterface private interface Writer { void write(DataOutputStream out) throws IOException; }
    @FunctionalInterface private interface Reader<T> { T read(DataInputStream in) throws IOException; }
}
