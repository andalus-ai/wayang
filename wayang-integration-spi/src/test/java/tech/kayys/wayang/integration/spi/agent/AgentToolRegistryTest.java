package tech.kayys.wayang.integration.spi.agent;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
class AgentToolRegistryTest {
 private static final AgentToolDescriptor TOOL=new AgentToolDescriptor("database.customer.lookup","1.0.0","Look up customer","Read a customer record","{\"type\":\"object\"}","{\"type\":\"object\"}",false,true,false,"database.postgres","customer.lookup");
 @Test void authorizesBeforeProviderAndPassesSafeAuthorization(){var expected=new AgentToolAuthorization("conn-1","postgres",Map.of("scope","read"));var r=new AgentToolRegistry(List.of(provider()),(i,d)->{assertEquals(TOOL,d);return expected;});assertArrayEquals(new byte[]{7,8},r.invoke(invocation()).toCompletableFuture().join().output());}
 @Test void deniedCallsNeverReachProvider(){var called=new java.util.concurrent.atomic.AtomicBoolean();var r=new AgentToolRegistry(List.of(provider(called)),(i,d)->{throw new SecurityException("denied");});CompletionException e=assertThrows(CompletionException.class,()->r.invoke(invocation()).toCompletableFuture().join());assertInstanceOf(SecurityException.class,e.getCause());assertFalse(called.get());}
 @Test void rejectsDuplicateToolAndProviderIds(){assertThrows(IllegalArgumentException.class,()->new AgentToolRegistry(List.of(provider(),provider()),(i,d)->AgentToolAuthorization.none()));assertThrows(IllegalArgumentException.class,()->new AgentToolRegistry(List.of(provider(),provider("other")),(i,d)->AgentToolAuthorization.none()));}
 @Test void rejectsExpiredInvocation(){var r=new AgentToolRegistry(List.of(provider()),(i,d)->fail("must not authorize"));var expired=new AgentToolInvocation("inv-2",TOOL.toolId(),"tenant-a","project-a","agent-a","run-a","actor-a",null,Instant.now().minusSeconds(1),"corr-2",new byte[0]);assertThrows(CompletionException.class,()->r.invoke(expired).toCompletableFuture().join());}
 private static AgentToolInvocation invocation(){return new AgentToolInvocation("inv-1",TOOL.toolId(),"tenant-a","project-a","agent-a","run-a","actor-a",null,Instant.now().plusSeconds(5),"corr-1",new byte[]{1});}
 private static AgentToolProvider provider(){return provider(new java.util.concurrent.atomic.AtomicBoolean());}
 private static AgentToolProvider provider(String id){return provider(id,new java.util.concurrent.atomic.AtomicBoolean());}
 private static AgentToolProvider provider(java.util.concurrent.atomic.AtomicBoolean called){return provider("example.native",called);}
 private static AgentToolProvider provider(String id,java.util.concurrent.atomic.AtomicBoolean called){return new AgentToolProvider(){public String providerId(){return id;}public Collection<AgentToolDescriptor> tools(){return List.of(TOOL);}public CompletionStage<AgentToolResult> invoke(String id,AgentToolInvocation i,AgentToolAuthorization a){called.set(true);return CompletableFuture.completedFuture(new AgentToolResult("SUCCESS",Map.of(),new byte[]{7,8}));}};}
}
