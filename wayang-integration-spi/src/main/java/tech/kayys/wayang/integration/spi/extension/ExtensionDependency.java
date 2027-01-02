package tech.kayys.wayang.integration.spi.extension;

import java.util.Objects;

/** Required extension dependency; the upper version bound is exclusive when supplied. */
public record ExtensionDependency(
        String extensionId,
        String minimumVersion,
        String maximumVersionExclusive,
        boolean optional) {
    public ExtensionDependency {
        extensionId = Identifier.require(extensionId, "extensionId");
        minimumVersion = ExtensionVersion.parse(minimumVersion).toString();
        if (maximumVersionExclusive != null) {
            maximumVersionExclusive = ExtensionVersion.parse(maximumVersionExclusive).toString();
            if (ExtensionVersion.parse(minimumVersion).compareTo(
                    ExtensionVersion.parse(maximumVersionExclusive)) >= 0) {
                throw new IllegalArgumentException("maximumVersionExclusive must be greater than minimumVersion");
            }
        }
    }

    public boolean accepts(ExtensionVersion candidate) {
        Objects.requireNonNull(candidate, "candidate");
        ExtensionVersion minimum = ExtensionVersion.parse(minimumVersion);
        return candidate.compareTo(minimum) >= 0
                && (maximumVersionExclusive == null
                || candidate.compareTo(ExtensionVersion.parse(maximumVersionExclusive)) < 0);
    }
}
