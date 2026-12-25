package tech.kayys.wayang.adapter.gamelan;

import java.util.Locale;

/**
 * What happens to a node that is waiting for a person, a timer or a message when the embedded release restarts. The wait is a long executor call
 * in the old process, so it needs a decision; each mode is a different trade-off, chosen with {@code WAYANG_WAIT_DURABILITY}.
 *
 * <ul>
 * <li>{@link #REDISPATCH} (default): the engine hands the node out again at start, the node runs again and recreates its wait. Simple and needs no
 * extra state; with a durable wait registry (<code>WAYANG_STATE_DIR</code>) the person keeps the <em>same ticket and token</em>, otherwise gets a new one; anything the node did before it parked runs again (at-least-once).</li>
 * <li>{@link #NATIVE}: the executor reports the node as waiting and returns at once; the engine keeps the node as waiting, the ticket and what is
 * needed to finish the node are kept in <code>WAYANG_STATE_DIR</code>, and finishing the wait is a signal to the engine. After a restart the person keeps the same
 * ticket and token <em>and the node does not run again</em>, so nothing it did before waiting repeats. Needs <code>WAYANG_STATE_DIR</code>; embedded releases only.</li>
 * <li>{@link #NONE}: nothing is done. A run that was waiting stays {@code RUNNING} without a ticket after a restart until someone cancels it.
 * For releases whose processes never wait, or that handle it themselves.</li>
 * </ul>
 *
 * Not offered, deliberately refused instead of silently ignored: {@code tickets}. It was meant for an engine that has no node-level wait (the
 * ticket persisted by Wayang, the original task completed after a restart); the embedded Gamelan has node-level waits (Gamelan #237), so
 * {@link #NATIVE} does that there. See docs/architecture/DEPLOYMENT-MODES.md.
 */
public enum WaitDurability {
    REDISPATCH,
    NATIVE,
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
            case "native":
                return NATIVE;
            case "tickets":
                throw new IllegalStateException(ENV + " mode 'tickets' is not offered: native does the same on an engine with node-level waits; use redispatch, native or none");
            default:
                throw new IllegalStateException(ENV + " must be redispatch, native or none");
        }
    }
}
