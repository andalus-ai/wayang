package tech.kayys.wayang.api.definition;
import java.util.*;
import tech.kayys.wayang.runtime.ComponentDescriptor;
import tech.kayys.wayang.runtime.ComponentRegistry;

/** Resolves domain-extracted requirements against trusted server registries. */
public final class WorkspaceReleaseDependencyResolver {
 private final NodeDescriptorRegistry nodes;
 private final CapabilityPackRegistry packs;
 private final EngineAdapterRegistry adapters;
 private final ComponentRegistry components;
 public WorkspaceReleaseDependencyResolver(NodeDescriptorRegistry nodes, CapabilityPackRegistry packs, EngineAdapterRegistry adapters, ComponentRegistry components) {
  this.nodes=Objects.requireNonNull(nodes); this.packs=Objects.requireNonNull(packs); this.adapters=Objects.requireNonNull(adapters); this.components=Objects.requireNonNull(components);
 }
 /** Domain parsers supply typed requirements; untrusted Studio JSON is never interpreted as runtime authority. */
 public Resolution resolve(Collection<NodeRequirement> nodeRequirements, Collection<AdapterRequirement> adapterRequirements, Collection<String> runtimeRoots) {
  Map<String,NodeRequirement> ns=new TreeMap<>();
  if(nodeRequirements!=null) for(var r:nodeRequirements) if(ns.putIfAbsent(Objects.requireNonNull(r).typeId(),r)!=null) throw new ResolutionException("Duplicate node requirement '"+r.typeId()+"'");
  Map<String,AdapterRequirement> as=new TreeMap<>();
  if(adapterRequirements!=null) for(var r:adapterRequirements) if(as.putIfAbsent(Objects.requireNonNull(r).id(),r)!=null) throw new ResolutionException("Duplicate engine-adapter requirement '"+r.id()+"'");
  Set<String> packIds=new TreeSet<>(), roots=new TreeSet<>();
  List<ResolvedNode> rn=new ArrayList<>(); List<ResolvedAdapter> ra=new ArrayList<>();
  for(var r:ns.values()) {
   NodeDescriptor d=nodes.require(r.typeId());
   if(!d.descriptorVersion().equals(r.descriptorVersion())) throw new ResolutionException("Node '"+r.typeId()+"' descriptor version mismatch");
   if(!d.capabilityPack().equals(r.capabilityPack())) throw new ResolutionException("Node '"+r.typeId()+"' capability-pack ownership mismatch");
   var p=packs.require(r.capabilityPack(),r.capabilityPackVersion());
   NodeDescriptor owned=p.nodeDescriptors().stream().filter(x->x.typeId().equals(r.typeId())).findFirst().orElseThrow(()->new ResolutionException("Capability pack '"+p.id()+"' does not contribute node '"+r.typeId()+"'"));
   if(!owned.descriptorVersion().equals(r.descriptorVersion())) throw new ResolutionException("Capability-pack descriptor version mismatch for '"+r.typeId()+"'");
   packIds.add(p.id()); rn.add(new ResolvedNode(d.typeId(),d.descriptorVersion(),p.id(),p.version()));
  }
  if(runtimeRoots!=null) runtimeRoots.stream().filter(Objects::nonNull).map(String::trim).filter(x->!x.isEmpty()).forEach(roots::add);
  for(var r:as.values()) {
   EngineAdapterDescriptor a;
   try {
    a=adapters.require(r.id(),r.version());
   } catch (EngineAdapterRegistry.ResolutionException e) {
    throw new ResolutionException(e.getMessage());
   }
   ra.add(new ResolvedAdapter(a.id(),a.version()));
   roots.addAll(a.requiredRuntimeComponents());
  }
  List<ResolvedComponent> closure=components.resolve(roots).stream().map(c->new ResolvedComponent(c.id(),c.version())).toList();
  return new Resolution(List.copyOf(packIds),rn.stream().sorted(Comparator.comparing(ResolvedNode::typeId)).toList(),ra.stream().sorted(Comparator.comparing(ResolvedAdapter::id)).toList(),closure);
 }
 public record NodeRequirement(String typeId,String descriptorVersion,String capabilityPack,String capabilityPackVersion) { public NodeRequirement { check(typeId); check(descriptorVersion); check(capabilityPack); check(capabilityPackVersion); } }
 public record AdapterRequirement(String id,String version) { public AdapterRequirement { check(id); check(version); } }
 public record ResolvedNode(String typeId,String descriptorVersion,String capabilityPack,String capabilityPackVersion) {}
 public record ResolvedAdapter(String id,String version) {}
 public record ResolvedComponent(String id,String version) {}
 public record Resolution(List<String> capabilityPacks,List<ResolvedNode> nodeDescriptors,List<ResolvedAdapter> engineAdapters,List<ResolvedComponent> runtimeComponents) {
  public Resolution { capabilityPacks=List.copyOf(capabilityPacks); nodeDescriptors=List.copyOf(nodeDescriptors); engineAdapters=List.copyOf(engineAdapters); runtimeComponents=List.copyOf(runtimeComponents); }
 }
 private static void check(String s) { if(s==null||s.isBlank()) throw new IllegalArgumentException("Requirement fields must not be blank"); }
 public static final class ResolutionException extends IllegalArgumentException { public ResolutionException(String m){super(m);} }
}