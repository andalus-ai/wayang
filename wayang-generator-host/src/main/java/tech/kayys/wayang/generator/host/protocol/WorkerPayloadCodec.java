package tech.kayys.wayang.generator.host.protocol;

import tech.kayys.wayang.generator.spi.PlannedOutput;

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
import java.util.Map;
import java.util.Objects;

/**
 * Strict version-1 worker payload codec. Uses length-prefixed UTF-8 fields,
 * rejects malformed UTF-8, unknown versions, oversized fields and trailing bytes.
 * The outer frame codec remains payload-agnostic.
 */
public final class WorkerPayloadCodec {
    public static final int PAYLOAD_VERSION = 1;
    public static final int MAX_FIELD_BYTES = 4096;

    private WorkerPayloadCodec() { }

    public record Hello(String providerId, String providerApiVersion) {
        public Hello {
            requireIdentifier(providerId, "providerId");
            requireText(providerApiVersion, "providerApiVersion");
        }
    }

    public record OutputBegin(String relativePath, String artifactKind) {
        public OutputBegin {
            requireText(relativePath, "relativePath");
            requireIdentifier(artifactKind, "artifactKind");
        }
    }

    public record Diagnostic(String code, String message) {
        public Diagnostic {
            requireIdentifier(code, "code");
            requireText(message, "message");
        }
    }

    public record Failure(String code, String message) {
        public Failure {
            requireIdentifier(code, "code");
            requireText(message, "message");
        }
    }

    /** Resolves worker declaration to an exact immutable planner output. */
    public static PlannedOutput resolveOutput(OutputBegin declaration, Map<String, PlannedOutput> authorized) {
        Objects.requireNonNull(declaration, "declaration");
        Objects.requireNonNull(authorized, "authorized");
        PlannedOutput output = authorized.get(declaration.relativePath());
        if (output == null) throw new IllegalArgumentException("Worker requested an undeclared output path");
        if (!output.artifactKind().equals(declaration.artifactKind())) {
            throw new IllegalArgumentException("Worker output artifact kind does not match the plan");
        }
        return output;
    }

    public static byte[] encodeHello(Hello value) {
        return encode(out -> {
            writeString(out, value.providerId());
            writeString(out, value.providerApiVersion());
        });
    }

    public static Hello decodeHello(byte[] payload) {
        return decode(payload, in -> new Hello(readString(in), readString(in)));
    }

    public static byte[] encodeOutputBegin(OutputBegin value) {
        return encode(out -> {
            writeString(out, value.relativePath());
            writeString(out, value.artifactKind());
        });
    }

    public static OutputBegin decodeOutputBegin(byte[] payload) {
        return decode(payload, in -> new OutputBegin(readString(in), readString(in)));
    }

    public static byte[] encodeDiagnostic(Diagnostic value) {
        return encode(out -> {
            writeString(out, value.code());
            writeString(out, value.message());
        });
    }

    public static Diagnostic decodeDiagnostic(byte[] payload) {
        return decode(payload, in -> new Diagnostic(readString(in), readString(in)));
    }

    public static byte[] encodeFailure(Failure value) {
        return encode(out -> {
            writeString(out, value.code());
            writeString(out, value.message());
        });
    }

    public static Failure decodeFailure(byte[] payload) {
        return decode(payload, in -> new Failure(readString(in), readString(in)));
    }

    private static byte[] encode(Writer writer) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeByte(PAYLOAD_VERSION);
            writer.write(out);
            out.flush();
            return bytes.toByteArray();
        } catch (IOException impossible) {
            throw new IllegalStateException("In-memory payload encoding failed", impossible);
        }
    }

    private static <T> T decode(byte[] payload, Reader<T> reader) {
        Objects.requireNonNull(payload, "payload");
        if (payload.length == 0 || payload.length > 1 + 4 * (MAX_FIELD_BYTES + 2)) {
            throw new IllegalArgumentException("Worker payload length is outside the permitted range");
        }
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload));
            int version = in.readUnsignedByte();
            if (version != PAYLOAD_VERSION) throw new IllegalArgumentException("Unsupported worker payload version");
            T value = reader.read(in);
            if (in.available() != 0) throw new IllegalArgumentException("Trailing bytes in worker payload");
            return value;
        } catch (EOFException e) {
            throw new IllegalArgumentException("Truncated worker payload", e);
        } catch (IOException e) {
            throw new IllegalArgumentException("Malformed worker payload", e);
        }
    }

    private static void writeString(DataOutputStream out, String value) throws IOException {
        final byte[] bytes;
        try {
            ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .encode(java.nio.CharBuffer.wrap(value));
            bytes = new byte[encoded.remaining()];
            encoded.get(bytes);
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("Invalid Unicode in worker payload field", e);
        }
        if (bytes.length == 0 || bytes.length > MAX_FIELD_BYTES) {
            throw new IllegalArgumentException("Worker payload field length is outside the permitted range");
        }
        out.writeShort(bytes.length);
        out.write(bytes);
    }

    private static String readString(DataInputStream in) throws IOException {
        int length = in.readUnsignedShort();
        if (length == 0 || length > MAX_FIELD_BYTES) throw new IllegalArgumentException("Invalid worker payload field length");
        byte[] bytes = in.readNBytes(length);
        if (bytes.length != length) throw new EOFException("Truncated UTF-8 field");
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("Invalid UTF-8 in worker payload", e);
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
