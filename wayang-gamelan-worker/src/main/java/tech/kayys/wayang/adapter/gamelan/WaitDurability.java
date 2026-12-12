package tech.kayys.wayang.adapter.gamelan;

import java.util.Locale;

/**
 * What happens to a node that is waiting for a person, a timer or a message when the embedded release restarts. The wait is a long executor call
 * in the old process, so it needs a decision; each mode is a different trade-off, chosen with {@code WAYANG_WAIT_DURABILITY}.
 *
 * <ul>
 * <li>{@link #REDISPATCH} (default): the engine hands the node out again at start, the node runs again and recreates its wait. Simple and needs no
 * extra state; with a durable wait registry (<code>WAYANG_STATE_DIR</code>) the person keeps the <em>same ticket and token</em>, otherwise gets a new one; anything the node did before it parked runs again (at-least-once).</li>
 * <li>{@link #NONE}: nothing is done. A run that was waiting stays {@code RUNNING} without a ticket after a restart until someone cancels it.
 * For releases whose processes never wait, or that handle it themselves.</li>
 * </ul>
 *
 * Not built yet, deliberately refused instead of silently ignored: {@code tickets} (Wayang persists each ticket and completes the original task, the
 * token survives a restart) and {@code native} (the executor returns a WAITING result and a ticket completes as a signal on the run, so Gamelan owns
 * the wait). See docs/architecture/DEPLOYMENT-MODES.md.
 */
public enum WaitDurability {
    REDISPATCH,
    NONE;

    public static final String ENV = "WAYANG_WAIT_DURABILITY";

    /** @param value the environment value; null or blank means the default */
    public static WaitDurability parse(String value) {
        if (value == null || value.isBlank()) {
            return REDISPATCH;
        }
        String v = value.trim().toLowerCase(Locale.ROOT);
        switch (v) {
            case "redispatch":
                return REDISPATCH;
            case "none":
                return NONE;
            case "tickets":
            case "native":
                throw new IllegalStateException(ENV + " mode '" + v + "' is planned but not implemented yet; use redispatch or none");
            default:
                throw new IllegalStateException(ENV + " must be redispatch or none");
        }
    }
}
