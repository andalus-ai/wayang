package tech.kayys.wayang.integration.camel;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CamelExtensionRegistryTest {
    @Test
    void builtInsExposeOnlyReviewedLogicalIdentifiers() {
        CamelExtensionRegistry registry = CamelExtensionRegistry.builtIns();

        assertTrue(registry.supportsEndpoint("direct"));
        assertTrue(registry.supportsEndpoint("file"));
        assertTrue(registry.supportsPattern("wayang.multicast"));
        assertTrue(registry.supportsPattern("wayang.dynamic-router"));
        assertFalse(registry.supportsEndpoint("http"));
        assertFalse(registry.supportsPattern("camel.to"));
        assertEquals(1, registry.extensions().size());
    }

    @Test
    void extensionContributionsAreImmutableAndDiscoverable() {
        CamelRuntimeExtension extension = extension("acme.messaging",
                Set.of("acme-queue"), Set.of("acme.enrich"));
        CamelExtensionRegistry registry = new CamelExtensionRegistry(Set.of(extension));

        assertTrue(registry.supportsEndpoint("acme-queue"));
        assertTrue(registry.supportsPattern("acme.enrich"));
        assertEquals(Set.of("acme-queue"), registry.endpointComponents());
        assertEquals(Set.of("acme.enrich"), registry.eipPatterns());
        assertTrue(registry.executableCapabilityIds().isEmpty(),
                "declarations without executable providers must not be advertised");
        assertThrows(UnsupportedOperationException.class,
                () -> registry.extensions().clear());
    }

    @Test
    void duplicateExtensionIdsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new CamelExtensionRegistry(Set.of(
                extension("acme.messaging", Set.of("acme-queue"), Set.of()),
                extension("acme.messaging", Set.of("other-queue"), Set.of()))));
    }

    @Test
    void duplicateCapabilityOwnershipIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new CamelExtensionRegistry(Set.of(
                extension("acme.first", Set.of("acme-queue"), Set.of()),
                extension("acme.second", Set.of("acme-queue"), Set.of()))));
    }

    @Test
    void malformedLogicalIdentifiersAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new CamelExtensionRegistry(Set.of(
                extension("Acme.Messaging", Set.of("acme-queue"), Set.of()))));
        assertThrows(IllegalArgumentException.class, () -> new CamelExtensionRegistry(Set.of(
                extension("acme.messaging", Set.of("http://example.test"), Set.of()))));
    }

    private static CamelRuntimeExtension extension(String id, Set<String> endpoints, Set<String> patterns) {
        return new CamelRuntimeExtension() {
            @Override public String extensionId() { return id; }
            @Override public String version() { return "1.0.0"; }
            @Override public Set<String> endpointComponents() { return endpoints; }
            @Override public Set<String> eipPatterns() { return patterns; }
        };
    }
}
