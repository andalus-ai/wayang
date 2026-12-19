package tech.kayys.wayang.generator.host.protocol;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.util.Objects;

/** Strict bounded v1 payloads sent from the trusted host to a worker. */
public final class HostPayloadCodec {
    public static final int VERSION = 1;
    public static final int MAX_OPAQUE_DOCUMENT_BYTES = 1024 * 1024;
    private static final int MAX_IDENTIFIER_BYTES = 128;

    public record Plan(String providerId, String targetId, byte[] providerPlan) {
        public Plan {
            requireIdentifier(providerId, "providerId");
            requireIdentifier(targetId, "targetId");
            providerPlan = copyBounded(providerPlan, "providerPlan");
        }
        @Override public byte[] providerPlan() { return providerPlan.clone(); }
    }

    public record Generate(String targetId, byte[] generationRequest) {
        public Generate {
            requireIdentifier(targetId, "targetId");
            generationRequest = copyBounded(generationRequest, "generationRequest");
        }
        @Override public byte[] generationRequest() { return generationRequest.clone(); }
    }

    private HostPayloadCodec() { }

    public static byte[] encodePlan(Plan plan) {
        Objects.requireNonNull(plan, "plan");
        return encode(out -> {
            writeString(out, plan.providerId());
            writeString(out, plan.targetId());
            writeBytes(out, plan.providerPlan());
        });
    }

    public static Plan decodePlan(byte[] payload) {
        return decode(payload, in -> new Plan(readString(in), readString(in), readBytes(in)));
    }

    public static byte[] encodeGenerate(Generate generate) {
        Objects.requireNonNull(generate, "generate");
        return encode(out -> {
            writeString(out, generate.targetId());
            writeBytes(out, generate.generationRequest());
        });
    }

    public static Generate decodeGenerate(byte[] payload) {
        return decode(payload, in -> new Generate(readString(in), readBytes(in)));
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
            throw new IllegalStateException("In-memory host payload encoding failed", impossible);
        }
    }

    private static <T> T decode(byte[] payload, Reader<T> reader) {
        Objects.requireNonNull(payload, "payload");
        if (payload.length == 0 || payload.length > MAX_OPAQUE_DOCUMENT_BYTES + 2 * MAX_IDENTIFIER_BYTES + 16) {
            throw new IllegalArgumentException("Host payload length is outside the permitted range");
        }
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload));
            if (in.readUnsignedByte() != VERSION) throw new IllegalArgumentException("Unsupported host payload version");
            T value = reader.read(in);
            if (in.available() != 0) throw new IllegalArgumentException("Trailing bytes in host payload");
            return value;
        } catch (EOFException e) {
            throw new IllegalArgumentException("Truncated host payload", e);
        } catch (IOException e) {
            throw new IllegalArgumentException("Malformed host payload", e);
        }
    }

    private static void writeString(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (bytes.length == 0 || bytes.length > MAX_IDENTIFIER_BYTES) {
            throw new IllegalArgumentException("Host payload identifier length is invalid");
        }
        out.writeShort(bytes.length);
        out.write(bytes);
    }

    private static String readString(DataInputStream in) throws IOException {
        int length = in.readUnsignedShort();
        if (length == 0 || length > MAX_IDENTIFIER_BYTES) throw new IllegalArgumentException("Invalid host identifier length");
        byte[] bytes = in.readNBytes(length);
        if (bytes.length != length) throw new EOFException("Truncated host identifier");
        String value = java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        requireIdentifier(value, "identifier");
        return value;
    }

    private static void writeBytes(DataOutputStream out, byte[] value) throws IOException {
        if (value.length == 0 || value.length > MAX_OPAQUE_DOCUMENT_BYTES) {
            throw new IllegalArgumentException("Host document payload length is invalid");
        }
        out.writeInt(value.length);
        out.write(value);
    }

    private static byte[] readBytes(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length <= 0 || length > MAX_OPAQUE_DOCUMENT_BYTES) throw new IllegalArgumentException("Invalid host document length");
        byte[] bytes = in.readNBytes(length);
        if (bytes.length != length) throw new EOFException("Truncated host document");
        return bytes;
    }

    private static byte[] copyBounded(byte[] value, String name) {
        Objects.requireNonNull(value, name);
        if (value.length == 0 || value.length > MAX_OPAQUE_DOCUMENT_BYTES) {
            throw new IllegalArgumentException(name + " must be non-empty and bounded");
        }
        return value.clone();
    }

    private static void requireIdentifier(String value, String name) {
        if (value == null || !value.matches("[a-z][a-z0-9.-]{1,127}")) {
            throw new IllegalArgumentException(name + " must be a stable lowercase identifier");
        }
    }

    @FunctionalInterface private interface Writer { void write(DataOutputStream out) throws IOException; }
    @FunctionalInterface private interface Reader<T> { T read(DataInputStream in) throws IOException; }
}
