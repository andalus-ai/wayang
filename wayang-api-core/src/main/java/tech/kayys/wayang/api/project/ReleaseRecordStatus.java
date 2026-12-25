package tech.kayys.wayang.api.project;

import java.time.Instant;
import java.util.Objects;

/** Release metadata with its independent, monotonic retirement state. */
public record ReleaseRecordStatus(ReleaseRecord record, Instant retiredAt, String retiredBy) {
    public ReleaseRecordStatus {
        Objects.requireNonNull(record, "record");
        if ((retiredAt == null) != (retiredBy == null)) {
            throw new IllegalArgumentException("retiredAt and retiredBy must be supplied together");
        }
        if (retiredAt != null) {
            retiredAt = Instant.ofEpochMilli(retiredAt.toEpochMilli());
            if (retiredBy.isBlank() || retiredBy.length() > 128) {
                throw new IllegalArgumentException("Invalid release retirement actor");
            }
        }
    }

    public boolean retired() {
        return retiredAt != null;
    }
}
