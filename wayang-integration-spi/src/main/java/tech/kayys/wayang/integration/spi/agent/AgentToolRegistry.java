package tech.kayys.wayang.integration.spi.agent;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
/** Immutable agent-tool catalog and invocation boundary with mandatory authorization. */
public final class AgentToolRegistry {
 private final Map<String,AgentToolProvider> providersByTool;
 private final Map<String,AgentToolDescriptor> descriptors;
 private final AgentToolInvocationAuthorizer authorizer;
 public AgentToolRegistry(Collection<? extends AgentToolProvider> providers,AgentToolInvocationAuthorizer authorizer){
  Objects.requireNonNull(providers,"providers");this.authorizer=Objects.requireNonNull(authorizer,"authorizer");
  Map<String,AgentToolProvider> ps=new TreeMap<>();Set<String> ids=new HashSet<>();Map<String,AgentToolDescriptor> ds=new TreeMap<>();
  for(AgentToolProvider p:providers){Objects.requireNonNull(p,"provider");String id=required(p.providerId(),"providerId");
   if(!ids.add(id))throw new IllegalArgumentException("Duplicate agent tool provider identifier: "+id);
   Collection<AgentToolDescriptor> tools=Objects.requireNonNull(p.tools(),"provider tools");
   if(tools.isEmpty())throw new IllegalArgumentException("Agent tool provider must expose at least one tool: "+id);
   for(AgentToolDescriptor d:tools){Objects.requireNonNull(d,"tool descriptor");if(ds.putIfAbsent(d.toolId(),d)!=null)throw new IllegalArgumentException("Duplicate agent tool identifier: "+d.toolId());ps.put(d.toolId(),p);}
  }
  providersByTool=Collections.unmodifiableMap(ps);descriptors=Collections.unmodifiableMap(ds);
 }
 public static AgentToolRegistry discover(ClassLoader loader,AgentToolInvocationAuthorizer authorizer){
  Objects.requireNonNull(loader,"classLoader");List<AgentToolProvider> providers=new ArrayList<>();ServiceLoader.load(AgentToolProvider.class,loader).forEach(providers::add);return new AgentToolRegistry(providers,authorizer);
 }
 public List<AgentToolDescriptor> descriptors(){return List.copyOf(descriptors.values());}
 public boolean contains(String id){return id!=null&&descriptors.containsKey(id);}
 public AgentToolDescriptor requireDescriptor(String id){AgentToolDescriptor d=descriptors.get(id);if(d==null)throw new IllegalArgumentException("Unknown agent tool: "+id);return d;}
 public String providerId(String id){AgentToolProvider p=providersByTool.get(id);if(p==null)throw new IllegalArgumentException("Unknown agent tool: "+id);return p.providerId();}
 public CompletionStage<AgentToolResult> invoke(AgentToolInvocation invocation){
  Objects.requireNonNull(invocation,"invocation");AgentToolDescriptor d=descriptors.get(invocation.toolId());AgentToolProvider p=providersByTool.get(invocation.toolId());
  if(d==null||p==null)return CompletableFuture.failedFuture(new IllegalArgumentException("Unknown agent tool: "+invocation.toolId()));
  if(!invocation.deadline().isAfter(Instant.now()))return CompletableFuture.failedFuture(new TimeoutException("Agent tool deadline has expired"));
  try{AgentToolAuthorization a=Objects.requireNonNull(authorizer.authorize(invocation,d),"Agent tool authorizer returned null authorization");
   if(!invocation.deadline().isAfter(Instant.now()))return CompletableFuture.failedFuture(new TimeoutException("Agent tool deadline expired during authorization"));
   return Objects.requireNonNull(p.invoke(invocation.toolId(),invocation,a),"Agent tool provider returned null CompletionStage").thenApply(r->Objects.requireNonNull(r,"Agent tool provider returned null result"));
  }catch(RuntimeException failure){return CompletableFuture.failedFuture(failure);}
 }
 private static String required(String v,String f){Objects.requireNonNull(v,f);if(v.isBlank()||!v.equals(v.trim()))throw new IllegalArgumentException(f+" must be non-blank and trimmed");return v;}
}
