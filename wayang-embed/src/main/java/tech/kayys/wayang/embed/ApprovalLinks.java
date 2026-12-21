package tech.kayys.wayang.embed;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import tech.kayys.wayang.runtime.ServiceHandler;

/**
 * Signed approve and reject links, for a person who decides by email instead of in a chat.
 *
 * <p>A trigger with {@code approvalLinks: true} gives each run a random {@code approvalKey} (192 bits). The connector {@code approval-link}
 * turns that key into two URLs, {@code <base>/approve?k=<key>&d=yes|no&e=<expiry>&s=<signature>}, where the signature is an HMAC-SHA256
 * over the key, the decision and the expiry. The key alone is a bearer secret; the signature stops anyone who holds one link from turning
 * a no into a yes or from extending the expiry. Nothing here decides anything: the {@code /approve} route (see {@link ReleaseTriggers})
 * verifies a link, shows a confirmation page on GET (mail scanners and link previews open links, so a GET never changes anything) and
 * completes the waiting approval only on a POST. A link works once: the task it answers is done afterwards.
 *
 * <p>On a studio server one process serves many tenants, so a link also names its {@code scope} (<code>tenant/trigger</code>) in the path,
 * {@code <base>/approve/<tenant>/<trigger>?...}, and the signature covers it. A release has one tenant and no scope.
 *
 * <p>Errors name configuration keys, never values.
 */
public final class ApprovalLinks {

    public static final String NAME = "approval-link";
    /** The release's secret for signing links (at least 32 characters), and its public base URL, both read by name from the release's secrets. */
    public static final String SECRET = "APPROVAL_LINK_SECRET";
    public static final String BASE_URL = "APPROVAL_BASE_URL";
    /** The variable a trigger with {@code approvalLinks: true} adds to each run. */
    public static final String KEY_VARIABLE = "approvalKey";
    /** The variable that carries the scope (<code>tenant/trigger</code>) on a server; empty in a release. */
    public static final String SCOPE_VARIABLE = "approvalScope";

    static final int MIN_SECRET = 32;
    static final int DEFAULT_TTL_MINUTES = 24 * 60;
    static final int MAX_TTL_MINUTES = 7 * 24 * 60;
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_-]{32}");
    private static final Pattern SCOPE = Pattern.compile("[A-Za-z0-9_.-]{1,64}/[A-Za-z0-9_-]{1,64}");
    private static final Pattern SIGNATURE = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private ApprovalLinks() {
    }

    /** A fresh random key for one run. */
    public static String newKey() {
        byte[] b = new byte[24];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    public static boolean validKey(Object key) {
        return key instanceof String s && KEY.matcher(s).matches();
    }

    /** The URL a person's mail will carry; only https, or http for a machine's own loopback address (a desktop demo). */
    static String checkedBase(String raw) {
        if (raw == null || raw.isBlank() || raw.length() > 300) {
            throw new IllegalArgumentException(BASE_URL + " must be the public URL of this release, such as https://assistant.example.com");
        }
        URI u;
        try {
            u = new URI(raw.strip());
        } catch (java.net.URISyntaxException e) {
            throw new IllegalArgumentException(BASE_URL + " is not a valid URL");
        }
        String host = u.getHost();
        boolean loopback = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "[::1]".equals(host);
        boolean ok = host != null && u.getUserInfo() == null && u.getRawQuery() == null && u.getRawFragment() == null
                && ("https".equalsIgnoreCase(u.getScheme()) || ("http".equalsIgnoreCase(u.getScheme()) && loopback));
        if (!ok) {
            throw new IllegalArgumentException(BASE_URL + " must be an https URL without credentials, query or fragment (http is allowed only for localhost)");
        }
        String s = u.toString();
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }

    public static boolean validScope(String scope) {
        return scope != null && SCOPE.matcher(scope).matches();
    }

    static String sign(String secret, String scope, String key, String decision, long expiresAt) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            // a scoped link (a server) signs the scope too, under its own prefix, so a release link is never valid on a server or the other way round
            String msg = scope == null ? "wayang-approval-v1|" + key + "|" + decision + "|" + expiresAt
                    : "wayang-approval-v1s|" + scope + "|" + key + "|" + decision + "|" + expiresAt;
            byte[] out = mac.doFinal(msg.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(out);
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is not available");
        }
    }

    /** What a verified link says. */
    public record Decision(String key, boolean approved) {
    }

    /**
     * @return the key and decision when the signature matches and the link has not expired, otherwise empty (the caller says only
     *         "not valid or expired": no detail about which part was wrong)
     */
    public static Optional<Decision> verify(String secret, Map<String, String> params, Instant now) {
        return verify(secret, null, params, now);
    }

    /** As {@link #verify(String, Map, Instant)} for a link of a server, which names its {@code scope} (<code>tenant/trigger</code>) in the path. */
    public static Optional<Decision> verify(String secret, String scope, Map<String, String> params, Instant now) {
        if (secret == null || secret.length() < MIN_SECRET || params == null) {
            return Optional.empty();
        }
        String k = params.get("k");
        String d = params.get("d");
        String e = params.get("e");
        String s = params.get("s");
        if (!validKey(k) || !("yes".equals(d) || "no".equals(d)) || e == null || e.length() > 12 || s == null || !SIGNATURE.matcher(s).matches()) {
            return Optional.empty();
        }
        long exp;
        try {
            exp = Long.parseLong(e);
        } catch (NumberFormatException x) {
            return Optional.empty();
        }
        boolean same = MessageDigest.isEqual(sign(secret, scope, k, d, exp).getBytes(StandardCharsets.UTF_8), s.getBytes(StandardCharsets.UTF_8));
        if (!same || now.getEpochSecond() > exp) {
            return Optional.empty();
        }
        return Optional.of(new Decision(k, "yes".equals(d)));
    }

    /**
     * The connector. Node configuration: {@code secret} (the signing secret, {@code ${secret:APPROVAL_LINK_SECRET}}), {@code baseUrl}
     * ({@code ${secret:APPROVAL_BASE_URL}}) and optional {@code ttlMinutes} (1 to 10080, default 1440); inputs: {@code key} (the run's
     * {@code approvalKey}) and, on a server, {@code scope} (the run's {@code approvalScope}). Outputs {@code approveUrl}, {@code rejectUrl} and {@code expiresAt}.
     */
    public static ServiceHandler.Connector connector(Clock clock) {
        return new ServiceHandler.Connector() {
            @Override
            public Map<String, Object> call(Map<String, Object> inputs) {
                throw new IllegalArgumentException("approval-link needs its node configuration (secret and baseUrl)");
            }

            @Override
            public Map<String, Object> call(Map<String, Object> config, Map<String, Object> inputs) {
                Object secret = config.get("secret");
                if (!(secret instanceof String s) || s.length() < MIN_SECRET) {
                    throw new IllegalArgumentException("approval-link: the signing secret (" + SECRET + ") must be at least " + MIN_SECRET + " characters");
                }
                String base = checkedBase(config.get("baseUrl") instanceof String b ? b : null);
                int ttl = DEFAULT_TTL_MINUTES;
                if (config.get("ttlMinutes") != null) {
                    try {
                        ttl = Integer.parseInt(String.valueOf(config.get("ttlMinutes")).strip());
                    } catch (NumberFormatException e) {
                        ttl = -1;
                    }
                    if (ttl < 1 || ttl > MAX_TTL_MINUTES) {
                        throw new IllegalArgumentException("approval-link: ttlMinutes must be from 1 to " + MAX_TTL_MINUTES);
                    }
                }
                Object key = inputs.get("key");
                if (!validKey(key)) {
                    throw new IllegalArgumentException("approval-link: no approval key on this run (the trigger needs approvalLinks: true)");
                }
                Object sc = inputs.get("scope");
                String scope = sc == null || (sc instanceof String t0 && t0.isBlank()) ? null : sc instanceof String t1 && validScope(t1) ? t1 : "";
                if ("".equals(scope)) {
                    throw new IllegalArgumentException("approval-link: the scope on this run is not valid");
                }
                long exp = clock.instant().plusSeconds(ttl * 60L).getEpochSecond();
                Map<String, Object> out = new java.util.LinkedHashMap<>();
                out.put("approveUrl", url(base, s, scope, (String) key, "yes", exp));
                out.put("rejectUrl", url(base, s, scope, (String) key, "no", exp));
                out.put("expiresAt", Instant.ofEpochSecond(exp).toString());
                return out;
            }
        };
    }

    private static String url(String base, String secret, String scope, String key, String decision, long exp) {
        return base + "/approve" + (scope == null ? "" : "/" + scope) + "?k=" + key + "&d=" + decision + "&e=" + exp + "&s=" + sign(secret, scope, key, decision, exp);
    }
}
