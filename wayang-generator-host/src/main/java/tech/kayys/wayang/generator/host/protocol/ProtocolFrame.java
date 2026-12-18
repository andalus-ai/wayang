package tech.kayys.wayang.generator.host.protocol;

import java.util.Objects;
import java.util.UUID;

/** Immutable bounded protocol frame. Payload bytes are opaque to the framing layer. */
public record ProtocolFrame(int version, ProtocolFrameType type, UUID messageId, byte[] payload) {
    public ProtocolFrame {
        if (version <= 0 || version > 0xFFFF) throw new IllegalArgumentException("version must be positive");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(messageId, "messageId");
        payload = Objects.requireNonNull(payload, "payload").clone();
    }

    @Override
    public byte[] payload() {
        return payload.clone();
    }
}
