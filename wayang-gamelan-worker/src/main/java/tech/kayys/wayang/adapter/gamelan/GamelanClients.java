package tech.kayys.wayang.adapter.gamelan;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import tech.kayys.gamelan.engine.workflow.WorkflowDefinitionService;
import tech.kayys.gamelan.engine.workflow.WorkflowRunManager;
import tech.kayys.gamelan.sdk.client.GamelanClient;

/**
 * One Gamelan client per tenant (Gamelan scopes by tenant id), created lazily
 * against a single endpoint. Requires a client transport on the classpath, for
 * example {@code gamelan-sdk-client-remote}.
 *
 * <p>{@link #local} is the other mode: the Gamelan engine runs in the same JVM (an embedded release), so clients call its run manager and
 * definition service directly and there is no endpoint, key or network. It needs {@code gamelan-sdk-client-local} on the classpath.
 */
public final class GamelanClients implements Function<String, GamelanClient>, AutoCloseable {

    private final String endpoint;
    private final String apiKey;
    private final Duration timeout;
    private final Map<String, GamelanClient> clients = new ConcurrentHashMap<>();
    private final WorkflowRunManager runManager;
    private final WorkflowDefinitionService definitionService;

    public GamelanClients(String endpoint, String apiKey, Duration timeout) {
        this.endpoint = endpoint;
        this.apiKey = apiKey;
        this.timeout = timeout;
        this.runManager = null;
        this.definitionService = null;
    }

    private GamelanClients(WorkflowRunManager runManager, WorkflowDefinitionService definitionService, Duration timeout) {
        this.endpoint = null;
        this.apiKey = null;
        this.timeout = timeout;
        this.runManager = runManager;
        this.definitionService = definitionService;
    }

    /** Clients for an engine in this JVM; both services come from the embedded runtime's CDI container. */
    public static GamelanClients local(WorkflowRunManager runManager, WorkflowDefinitionService definitionService, Duration timeout) {
        if (runManager == null || definitionService == null) {
            throw new IllegalArgumentException("an embedded Gamelan needs its run manager and definition service");
        }
        return new GamelanClients(runManager, definitionService, timeout);
    }

    public boolean isLocal() {
        return runManager != null;
    }

    @Override
    public GamelanClient apply(String tenantId) {
        return clients.computeIfAbsent(tenantId, t -> {
            if (isLocal()) {
                return GamelanClient.builder().local(runManager, definitionService, t).timeout(timeout).build();
            }
            var b = GamelanClient.builder().endpoint(endpoint).tenantId(t).timeout(timeout);
            if (apiKey != null && !apiKey.isBlank()) {
                b.apiKey(apiKey);
            }
            return b.build();
        });
    }

    @Override
    public void close() {
        clients.values().forEach(GamelanClient::close);
        clients.clear();
    }
}
