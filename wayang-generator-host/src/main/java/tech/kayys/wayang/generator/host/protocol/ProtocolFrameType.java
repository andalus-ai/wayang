package tech.kayys.wayang.generator.host.protocol;

/** Stable protocol message identifiers. Numeric codes are wire values and must not be reordered. */
public enum ProtocolFrameType {
    HELLO(1),
    PLAN(2),
    GENERATE(3),
    VALIDATE(4),
    OUTPUT_BEGIN(5),
    OUTPUT_CHUNK(6),
    OUTPUT_END(7),
    DIAGNOSTIC(8),
    CANCEL(9),
    COMPLETE(10),
    FAILURE(11),
    VALIDATION_RESULT(12);

    private final int wireCode;

    ProtocolFrameType(int wireCode) {
        this.wireCode = wireCode;
    }

    public int wireCode() {
        return wireCode;
    }

    public static ProtocolFrameType fromWireCode(int code) {
        for (ProtocolFrameType type : values()) {
            if (type.wireCode == code) return type;
        }
        throw new IllegalArgumentException("Unknown generator protocol frame type: " + code);
    }
}
