package tech.kayys.wayang.runtime;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What a waiting node needs to be finished later without the process that parked it: the node's configuration and the variables it
 * saw. A restarted release has the ticket (see {@link WaitRegistry}) and the engine still holds the node as waiting, but not the
 * in-memory call that was parked on it, so it rebuilds the completion from this.
 *
 * <p>
 * The variables are the run's data, so a durable implementation is as sensitive as the run state: see {@link FileWaitContexts}.
 */
public interface WaitContexts {

    /** @param nodeId the engine's id of the waiting node; @param attempt its attempt number */
    record Context(String nodeId, int attempt, Map<String, Object> nodeConfiguration, Map<String, Object> vars) {
        public Context {
            nodeConfiguration = nodeConfiguration == null ? Map.of() : nodeConfiguration;
            vars = vars == null ? Map.of() : vars;
        }
    }

    /** @throws IllegalStateException when the context is too large or too many nodes are waiting; nothing is kept then */
    void put(String token, Context context);

    Optional<Context> find(String token);

    void remove(String token);

    /** Held in memory only: lost with the process. */
    final class InMemory implements WaitContexts {
        private final Map<String, Context> byToken = new ConcurrentHashMap<>();

        @Override
        public void put(String token, Context context) {
            byToken.put(token, context);
        }

        @Override
        public Optional<Context> find(String token) {
            return Optional.ofNullable(byToken.get(token));
        }

        @Override
        public void remove(String token) {
            byToken.remove(token);
        }
    }
}
