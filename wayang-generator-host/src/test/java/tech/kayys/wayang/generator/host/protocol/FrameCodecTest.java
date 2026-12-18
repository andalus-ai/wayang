package tech.kayys.wayang.generator.host.protocol;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class FrameCodecTest {
    @Test
    void roundTripsVersionedFrameAndDefensivelyCopiesPayload() throws Exception {
        byte[] payload = new byte[]{1, 2, 3};
        ProtocolFrame original = new ProtocolFrame(1, ProtocolFrameType.OUTPUT_CHUNK, UUID.randomUUID(), payload);
        payload[0] = 99;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        FrameCodec.write(bytes, original, 16);

        ProtocolFrame decoded = FrameCodec.read(new ByteArrayInputStream(bytes.toByteArray()), 1, 16);
        assertEquals(original.messageId(), decoded.messageId());
        assertEquals(original.type(), decoded.type());
        assertArrayEquals(new byte[]{1, 2, 3}, decoded.payload());
        byte[] exposed = decoded.payload();
        exposed[0] = 88;
        assertArrayEquals(new byte[]{1, 2, 3}, decoded.payload());
    }

    @Test
    void rejectsOversizedPayloadBeforeWriting() {
        ProtocolFrame frame = new ProtocolFrame(1, ProtocolFrameType.PLAN, UUID.randomUUID(), new byte[9]);
        assertThrows(IOException.class, () -> FrameCodec.write(new ByteArrayOutputStream(), frame, 8));
    }

    @Test
    void rejectsNegativeAndOversizedDeclaredLengthsBeforeAllocation() throws Exception {
        assertInvalidLength(-1);
        assertInvalidLength(9);
    }

    private static void assertInvalidLength(int length) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(bytes);
        data.writeInt(0x5759414E);
        data.writeShort(1);
        data.writeByte(ProtocolFrameType.PLAN.wireCode());
        data.writeLong(1L);
        data.writeLong(2L);
        data.writeInt(length);
        assertThrows(IOException.class,
                () -> FrameCodec.read(new ByteArrayInputStream(bytes.toByteArray()), 1, 8));
    }

    @Test
    void rejectsWrongVersionMagicAndUnknownType() throws Exception {
        ProtocolFrame frame = new ProtocolFrame(1, ProtocolFrameType.HELLO, UUID.randomUUID(), new byte[0]);
        ByteArrayOutputStream valid = new ByteArrayOutputStream();
        FrameCodec.write(valid, frame, 8);
        assertThrows(IOException.class,
                () -> FrameCodec.read(new ByteArrayInputStream(valid.toByteArray()), 2, 8));

        byte[] wrongMagic = valid.toByteArray();
        wrongMagic[0] = 0;
        assertThrows(IOException.class,
                () -> FrameCodec.read(new ByteArrayInputStream(wrongMagic), 1, 8));

        byte[] unknownType = valid.toByteArray();
        unknownType[6] = 99;
        assertThrows(IOException.class,
                () -> FrameCodec.read(new ByteArrayInputStream(unknownType), 1, 8));
    }

    @Test
    void rejectsTruncatedPayload() throws Exception {
        ProtocolFrame frame = new ProtocolFrame(1, ProtocolFrameType.PLAN, UUID.randomUUID(), new byte[]{1, 2});
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        FrameCodec.write(bytes, frame, 8);
        byte[] truncated = java.util.Arrays.copyOf(bytes.toByteArray(), bytes.size() - 1);
        assertThrows(IOException.class,
                () -> FrameCodec.read(new ByteArrayInputStream(truncated), 1, 8));
    }
}
