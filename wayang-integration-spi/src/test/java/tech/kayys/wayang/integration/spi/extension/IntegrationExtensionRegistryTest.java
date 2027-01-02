package tech.kayys.wayang.integration.spi.extension;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IntegrationExtensionRegistryTest {
    @Test
    void registersCompatibleProvidersDeterministically() {
        var first = provider(descriptor("zeta.connector", "1.2.0", List.of()));
        var second = provider(descriptor("acme.native", "2.0.0", List.of()));
        var registry = new IntegrationExtensionRegistry(1, List.of(first, second));

        assertEquals(List.of("acme.native", "zeta.connector"),
                registry.descriptors().stream().map(IntegrationExtensionDescriptor::extensionId).toList());
        assertEquals(1, registry.extensionApiVersion());
    }

    @Test
    void rejectsDuplicateExtensionIds() {
        assertThrows(IllegalArgumentException.class, () -> new IntegrationExtensionRegistry(1, List.of(
                provider(descriptor("acme.connector", "1.0.0", List.of())),
                provider(descriptor("acme.connector", "2.0.0", List.of())))));
    }

    @Test
    void rejectsUnsupportedExtensionApiAndWayangApi() {
        var apiMismatch = provider(new IntegrationExtensionDescriptor("acme.connector", "1.0.0",
                2, 1, 3, Set.of(ExtensionKind.CONNECTOR), Set.of(), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new IntegrationExtensionRegistry(1, 1, List.of(apiMismatch)));

        var wayangMismatch = provider(new IntegrationExtensionDescriptor("acme.connector", "1.0.0",
                1, 2, 3, Set.of(ExtensionKind.CONNECTOR), Set.of(), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new IntegrationExtensionRegistry(1, List.of(wayangMismatch)));
    }

    @Test
    void validatesRequiredAndOptionalDependencies() {
        var dependent = provider(descriptor("acme.dependent", "1.0.0", List.of(
                new ExtensionDependency("acme.base", "1.2.0", "2.0.0", false))));
        assertThrows(IllegalArgumentException.class,
                () -> new IntegrationExtensionRegistry(1, List.of(dependent)));

        var base = provider(descriptor("acme.base", "1.5.0", List.of()));
        assertEquals(2, new IntegrationExtensionRegistry(1, List.of(dependent, base)).descriptors().size());
    }

    @Test
    void rejectsDependencyVersionMismatchAndCycles() {
        var base = provider(descriptor("acme.base", "2.0.0", List.of()));
        var dependent = provider(descriptor("acme.dependent", "1.0.0", List.of(
                new ExtensionDependency("acme.base", "1.0.0", "2.0.0", false))));
        assertThrows(IllegalArgumentException.class,
                () -> new IntegrationExtensionRegistry(1, List.of(base, dependent)));

        var a = provider(descriptor("acme.a", "1.0.0", List.of(
                new ExtensionDependency("acme.b", "1.0.0", null, false))));
        var b = provider(descriptor("acme.b", "1.0.0", List.of(
                new ExtensionDependency("acme.a", "1.0.0", null, false))));
        assertThrows(IllegalArgumentException.class,
                () -> new IntegrationExtensionRegistry(1, List.of(a, b)));
    }

    @Test
    void exposesExtensionKindsForStudioAndPublisherDiscovery() {
        var descriptor = descriptor("acme.connector", "1.0.0", List.of());
        var registry = new IntegrationExtensionRegistry(1, List.of(provider(descriptor)));
        assertTrue(registry.descriptors(ExtensionKind.CONNECTOR).contains(descriptor));
        assertTrue(registry.descriptors(ExtensionKind.AGENT_TOOL).isEmpty());
    }

    private static IntegrationExtensionDescriptor descriptor(
            String id, String version, List<ExtensionDependency> dependencies) {
        return new IntegrationExtensionDescriptor(id, version, 1, 1, 2,
                Set.of(ExtensionKind.CONNECTOR),
                Set.of(new ExtensionCapability(id + ".capability", ExtensionKind.CONNECTOR, "1.0.0")),
                dependencies);
    }

    private static IntegrationExtensionProvider provider(IntegrationExtensionDescriptor descriptor) {
        return () -> descriptor;
    }
}
