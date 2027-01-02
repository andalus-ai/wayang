package tech.kayys.wayang.api.definition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.ComponentDescriptor;
import tech.kayys.wayang.runtime.ComponentRegistry;
import tech.kayys.wayang.runtime.Profile;

class WorkspaceReleaseDependencyResolverTest {

    private NodeDescriptor node() {
        return new NodeDescriptor("wayang.process/task", "1.2.0", "Task", "process", "process-pack",
                null, Map.of(), List.of(), Map.of(), List.of("wayang.runtime.node"));
    }

    private CapabilityPackRegistry packs(NodeDescriptor node) {
        return CapabilityPackRegistry.fromProviders(List.of(new NodeDescriptorProvider() {
            @Override public String id() { return "process-pack"; }
            @Override public String capabilityPackVersion() { return "2.1.0"; }
            @Override public List<NodeDescriptor> nodeDescriptors() { return List.of(node); }
        }));
    }

    private ComponentRegistry components() {
        var base = new ComponentDescriptor("wayang.runtime.base", "1.0.0", ComponentDescriptor.Kind.NODE,
                "local", "", Set.of(), List.of(), ComponentDescriptor.IsolationLevel.IN_PROCESS, Set.of());
        var engine = new ComponentDescriptor("wayang.runtime.engine", "1.0.0", ComponentDescriptor.Kind.NODE,
                "local", "", Set.of(),
                List.of(new ComponentDescriptor.Dependency("wayang.runtime.base", "1.0.0")),
                ComponentDescriptor.IsolationLevel.IN_PROCESS, Set.of());
        var node = new ComponentDescriptor("wayang.runtime.node", "1.0.0", ComponentDescriptor.Kind.NODE,
                "local", "", Set.of(),
                List.of(new ComponentDescriptor.Dependency("wayang.runtime.base", "1.0.0")),
                ComponentDescriptor.IsolationLevel.IN_PROCESS, Set.of());
        return new ComponentRegistry(List.of(base, engine, node), Profile.FULL);
    }

    @Test
    void resolvesExactTrustedInventoryAndEveryDescriptorOwnedRuntimeRoot() {
        var node = node();
        var adapters = EngineAdapterRegistry.fromProviders(List.of(new EngineAdapterProvider() {
            @Override public String id() { return "engine-provider"; }
            @Override public String version() { return "1.0.0"; }
            @Override public List<EngineAdapterDescriptor> adapters() {
                return List.of(new EngineAdapterDescriptor("wayang.engine.process", "3.0.0",
                        id(), "process", List.of("wayang.runtime.engine"), List.of("apache-camel-core")));
            }
        }));
        var resolver = new WorkspaceReleaseDependencyResolver(
                NodeDescriptorRegistry.withDescriptors(List.of(node)), packs(node), adapters, components());

        var result = resolver.resolve(
                List.of(new WorkspaceReleaseDependencyResolver.NodeRequirement(
                        "wayang.process/task", "1.2.0", "process-pack", "2.1.0")),
                List.of(new WorkspaceReleaseDependencyResolver.AdapterRequirement(
                        "wayang.engine.process", "3.0.0")),
                List.of());

        assertEquals(List.of("process-pack"), result.capabilityPacks());
        assertEquals(1, result.nodeDescriptors().size());
        assertEquals(1, result.engineAdapters().size());
        assertEquals(List.of("apache-camel-core"), result.runtimeProviderIds());
        assertEquals(List.of("wayang.runtime.base", "wayang.runtime.engine", "wayang.runtime.node"),
                result.runtimeComponents().stream()
                        .map(WorkspaceReleaseDependencyResolver.ResolvedComponent::id).toList());
    }

    @Test
    void rejectsMismatchesMissingAdaptersDuplicatesAndUnavailableComponents() {
        var node = node();
        var resolver = new WorkspaceReleaseDependencyResolver(
                NodeDescriptorRegistry.withDescriptors(List.of(node)), packs(node),
                EngineAdapterRegistry.empty(), components());

        assertThrows(WorkspaceReleaseDependencyResolver.ResolutionException.class,
                () -> resolver.resolve(List.of(new WorkspaceReleaseDependencyResolver.NodeRequirement(
                        "wayang.process/task", "9.9.9", "process-pack", "2.1.0")), List.of(), List.of()));
        assertThrows(CapabilityPackRegistry.ResolutionException.class,
                () -> resolver.resolve(List.of(new WorkspaceReleaseDependencyResolver.NodeRequirement(
                        "wayang.process/task", "1.2.0", "process-pack", "8.0.0")), List.of(), List.of()));

        var adapter = new WorkspaceReleaseDependencyResolver.AdapterRequirement("wayang.engine.missing", "1.0.0");
        assertThrows(WorkspaceReleaseDependencyResolver.ResolutionException.class,
                () -> resolver.resolve(List.of(), List.of(adapter), List.of()));
        assertThrows(WorkspaceReleaseDependencyResolver.ResolutionException.class,
                () -> resolver.resolve(List.of(), List.of(adapter, adapter), List.of()));
        assertThrows(ComponentRegistry.ComponentResolutionException.class,
                () -> resolver.resolve(List.of(), List.of(), List.of("wayang.runtime.not-installed")));
        assertThrows(WorkspaceReleaseDependencyResolver.ResolutionException.class,
                () -> resolver.resolve(List.of(), List.of(), List.of("  ")));
    }
}