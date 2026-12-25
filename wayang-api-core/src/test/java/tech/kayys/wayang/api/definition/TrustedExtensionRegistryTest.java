package tech.kayys.wayang.api.definition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class TrustedExtensionRegistryTest {

    @Test
    void capabilityPackRegistryResolvesExactTrustedVersionAndOwnedDescriptors() {
        NodeDescriptor descriptor = node("acme-storage/read", "acme-storage");
        NodeDescriptorProvider provider = new NodeDescriptorProvider() {
            @Override public String id() { return "acme-storage"; }
            @Override public String capabilityPackVersion() { return "2.3.1"; }
            @Override public List<NodeDescriptor> nodeDescriptors() { return List.of(descriptor); }
        };

        CapabilityPackRegistry registry = CapabilityPackRegistry.fromProviders(List.of(provider));

        assertEquals("2.3.1", registry.require("acme-storage", "2.3.1").version());
        assertEquals(descriptor, registry.require("acme-storage", "2.3.1").nodeDescriptors().getFirst());
        assertThrows(CapabilityPackRegistry.ResolutionException.class,
                () -> registry.require("acme-storage", "2.3.0"));
        assertThrows(CapabilityPackRegistry.ResolutionException.class,
                () -> registry.require("missing-pack", "1.0.0"));
    }

    @Test
    void legacyCapabilityPackProviderIsDiscoverableButCannotResolveAnExactVersion() {
        NodeDescriptorProvider legacy = new NodeDescriptorProvider() {
            @Override public String id() { return "acme-storage"; }
            @Override public List<NodeDescriptor> nodeDescriptors() {
                return List.of(node("acme-storage/read", "acme-storage"));
            }
        };

        CapabilityPackRegistry registry = CapabilityPackRegistry.fromProviders(List.of(legacy));

        assertTrue(registry.find("acme-storage").isPresent());
        assertThrows(CapabilityPackRegistry.ResolutionException.class,
                () -> registry.require("acme-storage", "1.0.0"));
    }

    @Test
    void capabilityPackRegistryRejectsDuplicateProvidersAndForeignDescriptors() {
        NodeDescriptorProvider first = provider("acme-storage", "1.0.0",
                List.of(node("acme-storage/read", "acme-storage")));
        NodeDescriptorProvider duplicate = provider("acme-storage", "1.1.0", List.of());

        assertThrows(IllegalStateException.class,
                () -> CapabilityPackRegistry.fromProviders(List.of(first, duplicate)));
        assertThrows(IllegalStateException.class,
                () -> CapabilityPackRegistry.fromProviders(List.of(provider("acme-storage", "1.0.0",
                        List.of(node("other-pack/read", "other-pack"))))));
        assertThrows(IllegalArgumentException.class,
                () -> CapabilityPackRegistry.fromProviders(List.of(provider("acme-storage", "v1", List.of()))));
    }

    @Test
    void registriesRejectCrossPackNodeCollisionsAndCanonicalizeComponentRoots() {
        NodeDescriptorProvider storage = provider("acme-storage", "1.0.0",
                List.of(node("acme.shared/read", "acme-storage")));
        NodeDescriptorProvider integration = provider("acme-integration", "1.0.0",
                List.of(node("acme.shared/read", "acme-integration")));
        assertThrows(IllegalStateException.class,
                () -> CapabilityPackRegistry.fromProviders(List.of(storage, integration)));

        EngineAdapterDescriptor adapter = new EngineAdapterDescriptor("acme.engine.adapter",
                "1.0.0", "acme-engine", "acme-engine",
                List.of("acme.runtime.worker", "wayang.bpmn.control-flow"));
        assertEquals(List.of("acme.runtime.worker", "wayang.bpmn.control-flow"),
                adapter.requiredRuntimeComponents(), "runtime component roots are canonicalized");
    }

    @Test
    void engineAdapterRegistryResolvesExactVersionsAndRuntimeComponentClosureRoots() {
        EngineAdapterDescriptor adapter = new EngineAdapterDescriptor("acme.engine.adapter",
                "1.4.0", "acme-engine", "acme-engine",
                List.of("wayang.bpmn.control-flow", "acme.runtime.worker"));
        EngineAdapterProvider provider = new EngineAdapterProvider() {
            @Override public String id() { return "acme-engine"; }
            @Override public String version() { return "3.2.0"; }
            @Override public List<EngineAdapterDescriptor> adapters() { return List.of(adapter); }
        };

        EngineAdapterRegistry registry = EngineAdapterRegistry.fromProviders(List.of(provider));

        assertEquals(adapter, registry.require("acme.engine.adapter", "1.4.0"));
        assertEquals(List.of("acme.runtime.worker", "wayang.bpmn.control-flow"),
                registry.require("acme.engine.adapter", "1.4.0").requiredRuntimeComponents(),
                "runtime component roots are canonicalized");
        assertThrows(EngineAdapterRegistry.ResolutionException.class,
                () -> registry.require("acme.engine.adapter", "1.3.0"));
        assertThrows(EngineAdapterRegistry.ResolutionException.class,
                () -> registry.require("missing.engine.adapter", "1.0.0"));
    }

    @Test
    void engineAdapterRegistryRejectsDuplicateIdsForeignOwnershipAndInvalidVersions() {
        EngineAdapterProvider first = engineProvider("acme-engine", "1.0.0",
                List.of(adapter("acme.engine.adapter", "1.0.0", "acme-engine")));
        EngineAdapterProvider duplicate = engineProvider("other-engine", "1.0.0",
                List.of(adapter("acme.engine.adapter", "2.0.0", "other-engine")));

        assertThrows(IllegalStateException.class,
                () -> EngineAdapterRegistry.fromProviders(List.of(first, duplicate)));
        assertThrows(IllegalStateException.class,
                () -> EngineAdapterRegistry.fromProviders(List.of(engineProvider("acme-engine", "1.0.0",
                        List.of(adapter("acme.engine.adapter", "1.0.0", "foreign-engine"))))));
        assertThrows(IllegalArgumentException.class,
                () -> EngineAdapterRegistry.fromProviders(List.of(engineProvider("acme-engine", "latest", List.of()))));
        assertThrows(IllegalArgumentException.class,
                () -> new EngineAdapterDescriptor("acme.engine.adapter", "latest", "acme-engine",
                        "acme-engine", List.of()));
    }

    private static NodeDescriptorProvider provider(String id, String version, List<NodeDescriptor> descriptors) {
        return new NodeDescriptorProvider() {
            @Override public String id() { return id; }
            @Override public String capabilityPackVersion() { return version; }
            @Override public List<NodeDescriptor> nodeDescriptors() { return descriptors; }
        };
    }

    private static EngineAdapterProvider engineProvider(String id, String version,
            List<EngineAdapterDescriptor> adapters) {
        return new EngineAdapterProvider() {
            @Override public String id() { return id; }
            @Override public String version() { return version; }
            @Override public List<EngineAdapterDescriptor> adapters() { return adapters; }
        };
    }

    private static EngineAdapterDescriptor adapter(String id, String version, String providerId) {
        return new EngineAdapterDescriptor(id, version, providerId, "acme-engine", List.of());
    }

    private static NodeDescriptor node(String typeId, String packId) {
        return new NodeDescriptor(typeId, "1.0.0", "Test node", "test", packId,
                null, Map.of("type", "object"), List.of(), Map.of());
    }
}
