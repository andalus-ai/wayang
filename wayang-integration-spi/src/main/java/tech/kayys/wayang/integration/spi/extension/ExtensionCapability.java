package tech.kayys.wayang.integration.spi.extension;

import java.util.Objects;

/** A stable logical capability exported by an extension, independent of its execution engine. */
public record ExtensionCapability(String capabilityId, ExtensionKind kind, String version) {
    public ExtensionCapability {
        capabilityId = Identifier.require(capabilityId, "capabilityId");
        Objects.requireNonNull(kind, "kind");
        version = ExtensionVersion.parse(version).toString();
    }
}
