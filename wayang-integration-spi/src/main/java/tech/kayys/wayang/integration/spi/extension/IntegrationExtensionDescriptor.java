package tech.kayys.wayang.integration.spi.extension;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Immutable manifest for a trusted Wayang extension. */
public record IntegrationExtensionDescriptor(
        String extensionId,
        String version,
        int extensionApiVersion,
        int minimumWayangApiVersion,
        int maximumWayangApiVersionExclusive,
        Set<ExtensionKind> kinds,
        Set<ExtensionCapability> capabilities,
        List<ExtensionDependency> dependencies) {
    public IntegrationExtensionDescriptor {
        extensionId = Identifier.require(extensionId, "extensionId");
        String normalizedExtensionId = extensionId;
        version = ExtensionVersion.parse(version).toString();
        if (extensionApiVersion < 1 || minimumWayangApiVersion < 1
                || maximumWayangApiVersionExclusive <= minimumWayangApiVersion) {
            throw new IllegalArgumentException("Invalid extension or Wayang API compatibility range");
        }
        Objects.requireNonNull(kinds, "kinds");
        Objects.requireNonNull(capabilities, "capabilities");
        Objects.requireNonNull(dependencies, "dependencies");
        kinds = Set.copyOf(kinds);
        capabilities = Set.copyOf(capabilities);
        dependencies = List.copyOf(dependencies);
        Set<ExtensionKind> declaredKinds = kinds;
        String declaredExtensionId = extensionId;
        if (dependencies.stream().map(ExtensionDependency::extensionId).distinct().count() != dependencies.size()) {
            throw new IllegalArgumentException("An extension cannot declare the same dependency more than once");
        }
        if (declaredKinds.isEmpty()) throw new IllegalArgumentException("An extension must declare at least one kind");
        if (capabilities.stream().anyMatch(capability -> !declaredKinds.contains(capability.kind()))) {
            throw new IllegalArgumentException("Every capability kind must be declared by the extension");
        }
        if (dependencies.stream().anyMatch(dependency -> dependency.extensionId().equals(declaredExtensionId))) {
            throw new IllegalArgumentException("An extension cannot depend on itself");
        }
    }

    public boolean supportsWayangApi(int apiVersion) {
        return apiVersion >= minimumWayangApiVersion && apiVersion < maximumWayangApiVersionExclusive;
    }
}
