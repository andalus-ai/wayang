package tech.kayys.wayang.generator.host.protocol;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Objects;
import java.util.UUID;

/**
 * Length-prefixed, versioned frame codec. The framing layer bounds allocation before
 * reading payload bytes and rejects unknown versions/types and truncated frames.
 */
public final class FrameCodec {
    private static final int MAGIC = 0x5759414E; // "WYAN"
    private static final int HEADER_BYTES = 4 + 2 + 1 + 16 + 4;

    private FrameCodec() {
    }

    public static void write(OutputStream output, ProtocolFrame frame, int maxFrameBytes) throws IOException {
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(frame, "frame");
        requireLimit(maxFrameBytes);
        byte[] payload = frame.payload();
        if (payload.length > maxFrameBytes) throw new IOException("Protocol frame exceeds configured payload limit");
        DataOutputStream data = new DataOutputStream(output);
        data.writeInt(MAGIC);
        data.writeShort(frame.version());
        data.writeByte(frame.type().wireCode());
        data.writeLong(frame.messageId().getMostSignificantBits());
        data.writeLong(frame.messageId().getLeastSignificantBits());
        data.writeInt(payload.length);
        data.write(payload);
        data.flush();
    }

    public static ProtocolFrame read(InputStream input, int expectedVersion, int maxFrameBytes) throws IOException {
        Objects.requireNonNull(input, "input");
        requireLimit(maxFrameBytes);
        if (expectedVersion <= 0) throw new IllegalArgumentException("expectedVersion must be positive");
        DataInputStream data = new DataInputStream(input);
        int magic;
        try {
            magic = data.readInt();
        } catch (EOFException eof) {
            throw eof;
        }
        if (magic != MAGIC) throw new IOException("Invalid generator protocol frame magic");
        int version = data.readUnsignedShort();
        if (version != expectedVersion) throw new IOException("Unsupported generator protocol version: " + version);
        int typeCode = data.readUnsignedByte();
        ProtocolFrameType type;
        try {
            type = ProtocolFrameType.fromWireCode(typeCode);
        } catch (IllegalArgumentException invalid) {
            throw new IOException(invalid.getMessage(), invalid);
        }
        UUID messageId = new UUID(data.readLong(), data.readLong());
        int length = data.readInt();
        if (length < 0 || length > maxFrameBytes) throw new IOException("Invalid generator protocol payload length");
        byte[] payload = new byte[length];
        data.readFully(payload);
        return new ProtocolFrame(version, type, messageId, payload);
    }

    public static int headerBytes() {
        return HEADER_BYTES;
    }

    private static void requireLimit(int maxFrameBytes) {
        if (maxFrameBytes <= 0) throw new IllegalArgumentException("maxFrameBytes must be positive");
    }
}
