package tech.kayys.wayang.api.definition;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import tech.kayys.wayang.runtime.*;
class WorkspaceReleaseDependencyResolverTest {
 private NodeDescriptor node(){return new NodeDescriptor("wayang.process/task","1.2.0","Task","process","process-pack",null,Map.of(),List.of(),Map.of());}
 private CapabilityPackRegistry packs(NodeDescriptor n){return CapabilityPackRegistry.fromProviders(List.of(new NodeDescriptorProvider(){public String id(){return "process-pack";} public String capabilityPackVersion(){return "2.1.0";} public List<NodeDescriptor> nodeDescriptors(){return List.of(n);}}));}
 private ComponentRegistry components(){
  var base=new ComponentDescriptor("wayang.runtime.base","1.0.0",ComponentDescriptor.Kind.NODE,"local","",Set.of(),List.of(),ComponentDescriptor.IsolationLevel.IN_PROCESS,Set.of());
  var engine=new ComponentDescriptor("wayang.runtime.engine","1.0.0",ComponentDescriptor.Kind.NODE,"local","",Set.of(),List.of(new ComponentDescriptor.Dependency("wayang.runtime.base","1.0.0")),ComponentDescriptor.IsolationLevel.IN_PROCESS,Set.of());
  return new ComponentRegistry(List.of(base,engine),Profile.FULL);
 }
 @Test void resolvesExactTrustedInventoryAndTransitiveClosure(){
  var n=node();
  var adapters=EngineAdapterRegistry.fromProviders(List.of(new EngineAdapterProvider(){public String id(){return "engine-provider";} public String version(){return "1.0.0";} public List<EngineAdapterDescriptor> adapters(){return List.of(new EngineAdapterDescriptor("wayang.engine.process","3.0.0",id(),"process",List.of("wayang.runtime.engine")));}}));
  var resolver=new WorkspaceReleaseDependencyResolver(NodeDescriptorRegistry.withDescriptors(List.of(n)),packs(n),adapters,components());
  var result=resolver.resolve(List.of(new WorkspaceReleaseDependencyResolver.NodeRequirement("wayang.process/task","1.2.0","process-pack","2.1.0")),List.of(new WorkspaceReleaseDependencyResolver.AdapterRequirement("wayang.engine.process","3.0.0")),List.of());
  assertEquals(List.of("process-pack"),result.capabilityPacks()); assertEquals(1,result.nodeDescriptors().size()); assertEquals(1,result.engineAdapters().size());
  assertEquals(List.of("wayang.runtime.base","wayang.runtime.engine"),result.runtimeComponents().stream().map(WorkspaceReleaseDependencyResolver.ResolvedComponent::id).toList());
 }
 @Test void rejectsMismatchesMissingAdaptersDuplicatesAndUnavailableComponents(){
  var n=node(); var resolver=new WorkspaceReleaseDependencyResolver(NodeDescriptorRegistry.withDescriptors(List.of(n)),packs(n),EngineAdapterRegistry.empty(),components());
  assertThrows(WorkspaceReleaseDependencyResolver.ResolutionException.class,()->resolver.resolve(List.of(new WorkspaceReleaseDependencyResolver.NodeRequirement("wayang.process/task","9.9.9","process-pack","2.1.0")),List.of(),List.of()));
  assertThrows(CapabilityPackRegistry.ResolutionException.class,()->resolver.resolve(List.of(new WorkspaceReleaseDependencyResolver.NodeRequirement("wayang.process/task","1.2.0","process-pack","8.0.0")),List.of(),List.of()));
  var a=new WorkspaceReleaseDependencyResolver.AdapterRequirement("wayang.engine.missing","1.0.0");
  assertThrows(WorkspaceReleaseDependencyResolver.ResolutionException.class,()->resolver.resolve(List.of(),List.of(a),List.of()));
  assertThrows(WorkspaceReleaseDependencyResolver.ResolutionException.class,()->resolver.resolve(List.of(),List.of(a,a),List.of()));
  assertThrows(ComponentRegistry.ComponentResolutionException.class,()->resolver.resolve(List.of(),List.of(),List.of("wayang.runtime.not-installed")));
 }
}