package tech.kayys.wayang.embed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ApprovalLinksTest {

    private static final String SECRET = "s".repeat(40);
    private static final Instant NOW = Instant.parse("2026-12-21T10:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private static Map<String, String> params(String url) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String kv : url.substring(url.indexOf('?') + 1).split("&")) {
            int i = kv.indexOf('=');
            m.put(kv.substring(0, i), kv.substring(i + 1));
        }
        return m;
    }

    private Map<String, Object> mint(String secret, String base, Object ttl, Object key) throws Exception {
        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("secret", secret);
        cfg.put("baseUrl", base);
        if (ttl != null) {
            cfg.put("ttlMinutes", ttl);
        }
        Map<String, Object> in = new LinkedHashMap<>();
        in.put("key", key);
        return ApprovalLinks.connector(clock).call(cfg, in);
    }

    @Test
    void aMintedLinkVerifiesAsExactlyWhatItSaysAndExpires() throws Exception {
        String key = ApprovalLinks.newKey();
        var out = mint(SECRET, "https://assistant.example.com/", 60, key);
        String yes = (String) out.get("approveUrl");
        String no = (String) out.get("rejectUrl");
        assertTrue(yes.startsWith("https://assistant.example.com/approve?k=" + key + "&d=yes&e="), yes);
        assertEquals(NOW.plusSeconds(3600).toString(), out.get("expiresAt"));
        var a = ApprovalLinks.verify(SECRET, params(yes), NOW).orElseThrow();
        assertEquals(key, a.key());
        assertTrue(a.approved());
        assertFalse(ApprovalLinks.verify(SECRET, params(no), NOW).orElseThrow().approved());
        assertTrue(ApprovalLinks.verify(SECRET, params(yes), NOW.plusSeconds(3600)).isPresent(), "valid up to the second it expires");
        assertTrue(ApprovalLinks.verify(SECRET, params(yes), NOW.plusSeconds(3601)).isEmpty(), "and not after");
        assertEquals(43, params(yes).get("s").length());
        assertTrue(ApprovalLinks.newKey().length() == 32 && !ApprovalLinks.newKey().equals(ApprovalLinks.newKey()));
    }

    @Test
    void aLinkCannotBeChangedOrUsedWithAnotherSecret() throws Exception {
        String key = ApprovalLinks.newKey();
        Map<String, String> yes = params((String) mint(SECRET, "https://x.example.com", null, key).get("approveUrl"));
        assertTrue(ApprovalLinks.verify(SECRET, yes, NOW).isPresent());
        Map<String, String> flipped = new LinkedHashMap<>(yes);
        flipped.put("d", "no"); // a no that was a yes: the signature covers the decision
        assertTrue(ApprovalLinks.verify(SECRET, flipped, NOW).isEmpty());
        Map<String, String> longer = new LinkedHashMap<>(yes);
        longer.put("e", String.valueOf(Long.parseLong(yes.get("e")) + 86400)); // and the expiry
        assertTrue(ApprovalLinks.verify(SECRET, longer, NOW).isEmpty());
        Map<String, String> other = new LinkedHashMap<>(yes);
        other.put("k", ApprovalLinks.newKey()); // and the key
        assertTrue(ApprovalLinks.verify(SECRET, other, NOW).isEmpty());
        assertTrue(ApprovalLinks.verify("t".repeat(40), yes, NOW).isEmpty(), "another release's secret");
        assertTrue(ApprovalLinks.verify("short", yes, NOW).isEmpty(), "a short secret never verifies");
        for (String drop : new String[] {"k", "d", "e", "s"}) {
            Map<String, String> m = new LinkedHashMap<>(yes);
            m.remove(drop);
            assertTrue(ApprovalLinks.verify(SECRET, m, NOW).isEmpty(), drop);
        }
        for (String bad : new String[] {"", "abc", "-1", "9".repeat(30), "1e9", "0x10"}) {
            Map<String, String> m = new LinkedHashMap<>(yes);
            m.put("e", bad);
            assertTrue(ApprovalLinks.verify(SECRET, m, NOW).isEmpty(), bad);
        }
        Map<String, String> garbage = new LinkedHashMap<>(yes);
        garbage.put("s", "!".repeat(43));
        assertTrue(ApprovalLinks.verify(SECRET, garbage, NOW).isEmpty());
        assertTrue(ApprovalLinks.verify(SECRET, null, NOW).isEmpty());
    }

    @Test
    void theConnectorRefusesBadConfigurationWithoutEchoingIt() throws Exception {
        String key = ApprovalLinks.newKey();
        var e1 = assertThrows(IllegalArgumentException.class, () -> mint("short-secret-value", "https://x.example.com", null, key));
        assertFalse(e1.getMessage().contains("short-secret-value"), e1.getMessage());
        for (String base : new String[] {null, "", "ftp://x.example.com", "http://example.com", "https://user:pw@x.example.com", "https://x.example.com?a=b",
                "https://x.example.com/#frag", "not a url", "https:///nohost"}) {
            var e = assertThrows(IllegalArgumentException.class, () -> mint(SECRET, base, null, key), String.valueOf(base));
            assertTrue(e.getMessage().contains(ApprovalLinks.BASE_URL), e.getMessage());
            assertFalse(e.getMessage().contains(SECRET));
        }
        assertEquals("http://localhost:8080", ApprovalLinks.checkedBase("http://localhost:8080/"));
        assertEquals("https://a.example.com/assistant", ApprovalLinks.checkedBase("https://a.example.com/assistant/"));
        for (Object ttl : new Object[] {0, -5, 10081, "x"}) {
            assertThrows(IllegalArgumentException.class, () -> mint(SECRET, "https://x.example.com", ttl, key), String.valueOf(ttl));
        }
        assertEquals(NOW.plusSeconds(10080 * 60L).toString(), mint(SECRET, "https://x.example.com", 10080, key).get("expiresAt"));
        for (Object bad : new Object[] {null, "", "short", "k".repeat(33), "!".repeat(32), 12}) {
            var e = assertThrows(IllegalArgumentException.class, () -> mint(SECRET, "https://x.example.com", null, bad));
            assertTrue(e.getMessage().contains("approvalLinks"), e.getMessage());
        }
    }

    @Test
    void aServerLinkNamesItsTenantAndTriggerAndTheSignatureCoversThem() throws Exception {
        String key = ApprovalLinks.newKey();
        Map<String, Object> cfg = Map.of("secret", SECRET, "baseUrl", "https://wayang.example.com", "ttlMinutes", 60);
        var out = ApprovalLinks.connector(clock).call(cfg, Map.of("key", key, "scope", "acme/mail"));
        String yes = (String) out.get("approveUrl");
        assertTrue(yes.startsWith("https://wayang.example.com/approve/acme/mail?k=" + key + "&d=yes&e="), yes);
        var q = params(yes);
        assertTrue(ApprovalLinks.verify(SECRET, "acme/mail", q, NOW).isPresent());
        assertTrue(ApprovalLinks.verify(SECRET, "acme/other", q, NOW).isEmpty(), "another trigger of the same tenant");
        assertTrue(ApprovalLinks.verify(SECRET, "evil/mail", q, NOW).isEmpty(), "another tenant");
        assertTrue(ApprovalLinks.verify(SECRET, null, q, NOW).isEmpty(), "a release does not honour a server's link");
        var release = params((String) ApprovalLinks.connector(clock).call(cfg, Map.of("key", key)).get("approveUrl"));
        assertTrue(ApprovalLinks.verify(SECRET, "acme/mail", release, NOW).isEmpty(), "and a server does not honour a release's link");
        assertTrue(ApprovalLinks.verify(SECRET, release, NOW).isPresent());
        // a blank scope (a release stamps an empty one) is no scope
        assertTrue(((String) ApprovalLinks.connector(clock).call(cfg, Map.of("key", key, "scope", "")).get("approveUrl")).contains("/approve?k="));
        for (String bad : new String[] {"acme", "acme/", "/mail", "a/b/c", "acme/ma il", "acme/mail?x=1", "../x/y", "a".repeat(65) + "/m"}) {
            assertThrows(IllegalArgumentException.class, () -> ApprovalLinks.connector(clock).call(cfg, Map.of("key", key, "scope", bad)), bad);
        }
        assertTrue(ApprovalLinks.validScope("acme.eu-1/mail_inbox"));
    }
}
