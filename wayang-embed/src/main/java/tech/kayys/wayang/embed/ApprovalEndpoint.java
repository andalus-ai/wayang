package tech.kayys.wayang.embed;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * What a signed approval link's page does, shared by a release ({@code /approve}) and a studio server ({@code /approve/<tenant>/<trigger>}):
 * verify the link, show a confirmation on GET (which never decides anything), complete the waiting approval on POST, once. The host only
 * says where the waiting approval is ({@link Backend}). Anything wrong with a link gets the same plain page; more than a few invalid
 * links in a minute get a 429 (a good link still works).
 */
public final class ApprovalEndpoint {

    /** A status and HTML. */
    public record Page(int status, String html) {
    }

    /** The human task that waits for a run's answer. */
    public record Waiting(String token, String title) {
    }

    /** The host's side: find and complete the waiting approval of the run that has this key. */
    public interface Backend {
        /** The oldest waiting human task of the run whose approval key is {@code key}, if any. */
        Optional<Waiting> find(String key);

        /** Completes it with {@code approved}; false when it is no longer waiting. */
        boolean complete(String token, boolean approved);

        /** True while the host is still restoring state after a restart, so a retry in a moment may succeed. */
        boolean restoring(String token);
    }

    private static final int MAX_FORM = 2048;
    private static final int BAD_PER_MINUTE = 30;
    private final Clock clock;
    private final AtomicInteger bad = new AtomicInteger();
    private volatile long window;

    public ApprovalEndpoint(Clock clock) {
        this.clock = clock;
    }

    private boolean tooManyBad() {
        long minute = clock.instant().getEpochSecond() / 60;
        if (minute != window) {
            window = minute;
            bad.set(0);
        }
        return bad.incrementAndGet() > BAD_PER_MINUTE;
    }

    /**
     * @param secret the signing secret ({@code null} or short: nothing is served)
     * @param scope  {@code tenant/trigger} on a server, {@code null} in a release
     */
    public Page handle(String secret, String scope, Backend backend, String method, Map<String, String> query, byte[] body) {
        if (secret == null || secret.length() < ApprovalLinks.MIN_SECRET) {
            return new Page(404, ApprovalPages.message("Not found", "There is nothing here."));
        }
        boolean post = "POST".equals(method);
        if (!post && !"GET".equals(method)) {
            return new Page(405, ApprovalPages.message("Not allowed", "Use the link from your email."));
        }
        Map<String, String> p = new HashMap<>();
        if (post) {
            if (body == null || body.length > MAX_FORM) {
                return new Page(413, ApprovalPages.message("Too large", "This request is too large."));
            }
            for (String kv : new String(body, StandardCharsets.UTF_8).split("&")) {
                int i = kv.indexOf('=');
                if (i > 0) {
                    p.put(java.net.URLDecoder.decode(kv.substring(0, i), StandardCharsets.UTF_8), java.net.URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8));
                }
            }
        } else if (query != null) {
            p.putAll(query);
        }
        var decision = ApprovalLinks.verify(secret, scope, p, clock.instant());
        if (decision.isEmpty()) {
            return tooManyBad() ? new Page(429, ApprovalPages.message("Slow down", "Too many attempts. Try again in a minute."))
                    : new Page(404, ApprovalPages.message("Link not valid", "This link is not valid or has expired."));
        }
        Waiting w = backend.find(decision.get().key()).orElse(null);
        if (w == null) {
            return gone();
        }
        String title = w.title() == null ? "" : w.title();
        if (!post) {
            return new Page(200, ApprovalPages.confirm(title.length() > 4000 ? title.substring(0, 4000) : title, decision.get().approved(), p.get("k"), p.get("d"), p.get("e"),
                    p.get("s"), scope));
        }
        if (!backend.complete(w.token(), decision.get().approved())) {
            return backend.restoring(w.token()) ? new Page(503, ApprovalPages.message("Try again", "The service is starting up. Press the button again in a moment.")) : gone();
        }
        return new Page(200, ApprovalPages.message(decision.get().approved() ? "Approved" : "Rejected", "Your answer was recorded."));
    }

    private static Page gone() {
        return new Page(410, ApprovalPages.message("Already answered", "Nothing is waiting for this link any more: it was answered, or the run is over."));
    }

    /** Constant-time equality of two keys. */
    public static boolean sameKey(Object a, String b) {
        return a instanceof String s && MessageDigest.isEqual(s.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
