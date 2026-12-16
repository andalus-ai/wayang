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

    /**
     * @param nodeId the engine's id of the waiting node; @param attempt its attempt number
     * @param expiresAtMillis when the wait ends in failure because the node's timeout ran out (epoch milliseconds), or null for no limit; the
     *                        engine enforces it, this only lets the release drop the ticket that nothing can finish any more
     */
    record Context(String nodeId, int attempt, Map<String, Object> nodeConfiguration, Map<String, Object> vars, Long expiresAtMillis) {
        public Context {
            nodeConfiguration = nodeConfiguration == null ? Map.of() : nodeConfiguration;
            vars = vars == null ? Map.of() : vars;
        }

        /** A wait with no time limit. */
        public Context(String nodeId, int attempt, Map<String, Object> nodeConfiguration, Map<String, Object> vars) {
            this(nodeId, attempt, nodeConfiguration, vars, null);
        }
    }

    /** @throws IllegalStateException when the context is too large or too many nodes are waiting; nothing is kept then */
    void put(String token, Context context);

    Optional<Context> find(String token);

    void remove(String token);

    /**
     * Tokens whose wait has a time limit that is due at {@code nowMillis} (a limit equal to now is due). A store that does not keep the limit
     * (the JDBC one does not yet: it needs a column) returns none, so its contexts are never dropped by the sweep, as before limits existed.
     */
    default java.util.List<String> expiredTokens(long nowMillis) {
        return java.util.List.of();
    }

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

        @Override
        public java.util.List<String> expiredTokens(long nowMillis) {
            return byToken.entrySet().stream()
                    .filter(e -> e.getValue().expiresAtMillis() != null && e.getValue().expiresAtMillis() <= nowMillis)
                    .map(Map.Entry::getKey)
                    .toList();
        }
    }
}
