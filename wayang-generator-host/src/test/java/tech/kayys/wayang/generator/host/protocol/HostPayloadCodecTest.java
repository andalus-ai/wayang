package tech.kayys.wayang.generator.host.protocol;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HostPayloadCodecTest {
    @Test
    void roundTripsPlanAndGeneratePayloadsDefensively() {
        byte[] planBytes = {1, 2, 3};
        HostPayloadCodec.Plan plan = new HostPayloadCodec.Plan("tech.kayys.quarkus", "java.service", planBytes);
        byte[] encodedPlan = HostPayloadCodec.encodePlan(plan);
        planBytes[0] = 9;
        assertArrayEquals(new byte[]{1, 2, 3}, HostPayloadCodec.decodePlan(encodedPlan).providerPlan());

        byte[] generationBytes = {4, 5, 6};
        HostPayloadCodec.Generate generate = new HostPayloadCodec.Generate("java.service", generationBytes);
        byte[] encodedGenerate = HostPayloadCodec.encodeGenerate(generate);
        generationBytes[0] = 9;
        assertArrayEquals(new byte[]{4, 5, 6}, HostPayloadCodec.decodeGenerate(encodedGenerate).generationRequest());
    }

    @Test
    void rejectsUnsupportedVersionTrailingBytesAndOversizedPayload() {
        byte[] valid = HostPayloadCodec.encodePlan(
                new HostPayloadCodec.Plan("tech.kayys.quarkus", "java.service", new byte[]{1}));
        valid[0] = 2;
        assertThrows(IllegalArgumentException.class, () -> HostPayloadCodec.decodePlan(valid));

        byte[] trailing = HostPayloadCodec.encodeGenerate(
                new HostPayloadCodec.Generate("java.service", new byte[]{1}));
        byte[] withTrailing = java.util.Arrays.copyOf(trailing, trailing.length + 1);
        assertThrows(IllegalArgumentException.class, () -> HostPayloadCodec.decodeGenerate(withTrailing));

        assertThrows(IllegalArgumentException.class,
                () -> new HostPayloadCodec.Generate("java.service",
                        new byte[HostPayloadCodec.MAX_OPAQUE_DOCUMENT_BYTES + 1]));
    }
}
