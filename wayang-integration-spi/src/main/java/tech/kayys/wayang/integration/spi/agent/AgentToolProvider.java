package tech.kayys.wayang.integration.spi.agent;
import java.util.Collection;
import java.util.concurrent.CompletionStage;
/** Trusted provider of agent-callable tools; implementations may be native or connector-backed. */
public interface AgentToolProvider {
 String providerId();
 Collection<AgentToolDescriptor> tools();
 CompletionStage<AgentToolResult> invoke(String toolId,AgentToolInvocation invocation,AgentToolAuthorization authorization);
}
