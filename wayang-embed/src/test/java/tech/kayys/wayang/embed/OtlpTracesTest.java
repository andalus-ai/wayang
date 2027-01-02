package tech.kayys.wayang.embed;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import tech.kayys.wayang.runtime.ServiceHandler;
import tech.kayys.wayang.runtime.json.Json;

/** Trace export: one span per request, the caller's trace continued, nothing sensitive in a span, and no way to hurt the service. */
class OtlpTracesTest {

    private static String bundle() {
        var m = tech.kayys.wayang.bpmn.ProcessModel.builder("order").name("Order").start("s").end("e").flow("s", "e").build();
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("format", "wayang.workspace");
        b.put("formatVersion", 1);
        b.put("project", Map.of("name", "Demo"));
        b.put("definitions", List.of(Map.of("kind", "PROCESS", "id", "order", "publishedVersion", 1, "document", tech.kayys.wayang.bpmn.ProcessMaps.toMap(m))));
        b.put("config", Map.of());
        b.put("requires", Map.of("secrets", List.of(), "externalSecrets", List.of(), "oauthConnections", List.of(), "config", List.of()));
        b.put("integrity", Map.of("sha256", "abc123"));
        return Json.write(b);
    }

    private static EmbeddedRuntime runtime() {
        Map<String, ServiceHandler.Connector> none = Map.of();
        return new EmbeddedRuntime(ReleaseBundle.parse(bundle()), none, null, null, null, Clock.systemUTC());
    }

    private static HttpResponse<byte[]> get(HttpService s, String path, Map<String, String> headers) throws Exception {
        HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + s.port() + path)).GET();
        headers.forEach(rb::header);
        return HttpClient.newHttpClient().send(rb.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private record Received(String path, Map<String, String> headers, String body) {
    }

    private static HttpServer collector(List<Received> into) throws IOException {
        HttpServer c = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        c.createContext("/", ex -> {
            Map<String, String> h = new LinkedHashMap<>();
            ex.getRequestHeaders().forEach((k, v) -> h.put(k.toLowerCase(java.util.Locale.ROOT), v.get(0)));
            into.add(new Received(ex.getRequestURI().getPath(), h, new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            ex.sendResponseHeaders(200, -1);
            ex.close();
        });
        c.start();
        return c;
    }

    private static void until(java.util.function.BooleanSupplier ok) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (!ok.getAsBoolean() && System.nanoTime() < end) {
            Thread.sleep(25);
        }
        assertTrue(ok.getAsBoolean(), "timed out waiting");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return (Map<String, Object>) o;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object o) {
        return (List<Object>) o;
    }

    @Test
    void oneSpanPerRequestContinuesTheCallersTraceAndHoldsNothingSensitive() throws Exception {
        List<Received> got = new CopyOnWriteArrayList<>();
        HttpServer c = collector(got);
        try {
            Map<String, String> env = Map.of("OTEL_EXPORTER_OTLP_ENDPOINT", "http://127.0.0.1:" + c.getAddress().getPort(),
                    "OTEL_EXPORTER_OTLP_HEADERS", "x-token=collector-token");
            OtlpTraces t = OtlpTraces.fromEnv(env::get, "Demo", "abc123", null);
            assertNotNull(t);
            String trace = "4bf92f3577b34da6a3ce929d0e0e4736";
            String parent = "00f067aa0ba902b7";
            try (var s = new HttpService(runtime(), "sekret", new InetSocketAddress("127.0.0.1", 0), 4096).withTracing(t).start()) {
                assertEquals(200, get(s, "/healthz", Map.of()).statusCode());
                var r = get(s, "/v1/runs/run-secret-id?token=QUERYSECRET", Map.of("Authorization", "Bearer sekret", "traceparent", "00-" + trace + "-" + parent + "-01",
                        "X-Request-Id", "req-1"));
                assertEquals(404, r.statusCode());
                until(() -> !got.isEmpty());
            }
            Received rec = got.get(0);
            assertEquals("/v1/traces", rec.path());
            assertEquals("collector-token", rec.headers().get("x-token"));
            assertEquals("application/json", rec.headers().get("content-type"));

            Map<String, Object> rs = map(list(map(Json.read(rec.body())).get("resourceSpans")).get(0));
            assertEquals("Demo", map(list(map(rs.get("resource")).get("attributes")).get(0)).get("key").equals("service.name")
                    ? map(map(list(map(rs.get("resource")).get("attributes")).get(0)).get("value")).get("stringValue") : null);
            List<Object> spans = list(map(list(rs.get("scopeSpans")).get(0)).get("spans"));
            assertEquals(1, spans.size(), "the probe is not traced, the API call is");
            Map<String, Object> span = map(spans.get(0));
            assertEquals(trace, span.get("traceId"), "the caller's trace is continued");
            assertEquals(parent, span.get("parentSpanId"));
            assertEquals("GET /v1/runs/{id}", span.get("name"));
            assertEquals(2, ((Number) span.get("kind")).intValue());
            assertTrue(Long.parseLong((String) span.get("endTimeUnixNano")) >= Long.parseLong((String) span.get("startTimeUnixNano")));
            assertEquals(16, ((String) span.get("spanId")).length());
            String all = rec.body();
            for (String secret : new String[] {"sekret", "QUERYSECRET", "run-secret-id", "collector-token"}) {
                assertFalse(all.contains(secret), "a span must not carry: " + secret);
            }
            assertTrue(all.contains("req-1"), "the request id correlates the span with the logs");
        } finally {
            c.stop(0);
        }
    }

    @Test
    void theSamplerReadsTheStandardValuesAndRefusesTheRestWithoutQuotingThem() {
        assertTrue(OtlpTraces.Sampler.parse(null, null).shouldSample("4bf92f3577b34da6a3ce929d0e0e4736", null), "the default exports a request that has no caller");
        assertFalse(OtlpTraces.Sampler.parse(null, null).shouldSample("4bf92f3577b34da6a3ce929d0e0e4736", false), "the default follows a caller that did not sample");
        assertTrue(OtlpTraces.Sampler.parse("always_on", null).shouldSample("4bf92f3577b34da6a3ce929d0e0e4736", false), "not parent based: the caller's flag is ignored");
        assertFalse(OtlpTraces.Sampler.parse("ALWAYS_OFF", null).shouldSample("4bf92f3577b34da6a3ce929d0e0e4736", true));
        assertTrue(OtlpTraces.Sampler.parse("parentbased_traceidratio", null).shouldSample("4bf92f3577b34da6a3ce929d0e0e4736", null), "no argument means ratio 1");
        for (String bad : new String[] {"sometimes", "parentbased_", "parentbased_parentbased_always_on", "jaeger_remote"}) {
            IllegalStateException e = assertThrows(IllegalStateException.class, () -> OtlpTraces.Sampler.parse(bad, null));
            assertTrue(e.getMessage().contains("OTEL_TRACES_SAMPLER"), e.getMessage());
            assertFalse(e.getMessage().contains(bad.isEmpty() ? "\u0000" : "'" + bad + "'"), "the value is not quoted");
        }
        for (String bad : new String[] {"half", "-0.1", "1.5", "NaN", "Infinity"}) {
            IllegalStateException e = assertThrows(IllegalStateException.class, () -> OtlpTraces.Sampler.parse("traceidratio", bad));
            assertTrue(e.getMessage().contains("OTEL_TRACES_SAMPLER_ARG"), e.getMessage());
            assertFalse(e.getMessage().contains(bad), "the value is not quoted: " + bad);
        }
    }

    @Test
    void aTraceIdRatioDecidesFromTheTraceIdAndKeepsAboutThatShare() {
        var sampler = OtlpTraces.Sampler.parse("traceidratio", "0.1");
        var random = new java.security.SecureRandom();
        int kept = 0;
        for (int i = 0; i < 20000; i++) {
            byte[] b = new byte[16];
            random.nextBytes(b);
            StringBuilder id = new StringBuilder();
            for (byte x : b) {
                id.append(String.format("%02x", x));
            }
            boolean first = sampler.shouldSample(id.toString(), null);
            assertEquals(first, sampler.shouldSample(id.toString(), null), "the same trace id always gets the same answer");
            assertEquals(first, OtlpTraces.Sampler.parse("traceidratio", "0.1").shouldSample(id.toString(), null), "so every service with this ratio agrees");
            if (first) {
                kept++;
            }
        }
        assertTrue(kept > 1600 && kept < 2400, "about 10% of 20000 traces, was " + kept);
        assertFalse(OtlpTraces.Sampler.parse("traceidratio", "0").shouldSample("4bf92f3577b34da6a3ce929d0e0e4736", null));
        assertTrue(OtlpTraces.Sampler.parse("traceidratio", "1").shouldSample("ffffffffffffffffffffffffffffffff", null));
        assertTrue(OtlpTraces.Sampler.parse("parentbased_traceidratio", "0").shouldSample("4bf92f3577b34da6a3ce929d0e0e4736", true), "a sampled caller wins");
        assertFalse(OtlpTraces.Sampler.parse("parentbased_traceidratio", "1").shouldSample("4bf92f3577b34da6a3ce929d0e0e4736", false), "an unsampled caller wins");
    }

    @Test
    void theServiceExportsWhatTheSamplerKeepsAndCountsWhatItLeavesOut() throws Exception {
        List<Received> got = new CopyOnWriteArrayList<>();
        HttpServer c = collector(got);
        try {
            String endpoint = "http://127.0.0.1:" + c.getAddress().getPort();
            String trace = "4bf92f3577b34da6a3ce929d0e0e4736";
            Map<String, String> auth = Map.of("Authorization", "Bearer sekret");
            // default (parent based, always on): a caller that did not sample is respected, one that did is exported
            OtlpTraces t = OtlpTraces.fromEnv(Map.of("OTEL_EXPORTER_OTLP_ENDPOINT", endpoint)::get, "Demo", "abc123", null);
            try (var s = new HttpService(runtime(), "sekret", new InetSocketAddress("127.0.0.1", 0), 4096).withTracing(t).start()) {
                var unsampled = new LinkedHashMap<>(auth);
                unsampled.put("traceparent", "00-" + trace + "-00f067aa0ba902b7-00");
                get(s, "/v1/runs/a", unsampled);
                var sampled = new LinkedHashMap<>(auth);
                sampled.put("traceparent", "00-" + trace + "-00f067aa0ba902b7-01");
                get(s, "/v1/runs/b", sampled);
                get(s, "/v1/runs/c", auth); // no caller: exported
                until(() -> got.stream().mapToInt(r -> r.body().split("\"traceId\"", -1).length - 1).sum() >= 2);
            }
            assertEquals(1, t.notSampled(), "only the unsampled caller's request was left out");
            int spans = got.stream().mapToInt(r -> r.body().split("\"traceId\"", -1).length - 1).sum();
            assertEquals(2, spans);

            // always_off exports nothing, even for a caller that sampled
            got.clear();
            OtlpTraces off = OtlpTraces.fromEnv(Map.of("OTEL_EXPORTER_OTLP_ENDPOINT", endpoint, "OTEL_TRACES_SAMPLER", "always_off")::get, "Demo", "abc123", null);
            try (var s = new HttpService(runtime(), "sekret", new InetSocketAddress("127.0.0.1", 0), 4096).withTracing(off).start()) {
                var sampled = new LinkedHashMap<>(auth);
                sampled.put("traceparent", "00-" + trace + "-00f067aa0ba902b7-01");
                get(s, "/v1/runs/d", sampled);
                get(s, "/v1/runs/e", auth);
            }
            assertEquals(2, off.notSampled());
            Thread.sleep(300);
            assertTrue(got.isEmpty(), "nothing is sent when the sampler keeps nothing");
        } finally {
            c.stop(0);
        }
    }

    @Test
    void aCollectorThatIsDownNeverAffectsRequestsAndTheWarningHidesTheUrlAndHeaders() throws Exception {
        List<String> warnings = new CopyOnWriteArrayList<>();
        OtlpTraces t = new OtlpTraces(URI.create("http://collector.internal.example:4318/v1/traces?key=URLSECRET"), Map.of("x-token", "HEADERSECRET"), "Demo", null,
                (u, h, b) -> {
                    throw new IOException("connect to collector.internal.example failed: URLSECRET HEADERSECRET");
                }, warnings::add);
        try (var s = new HttpService(runtime(), "sekret", new InetSocketAddress("127.0.0.1", 0), 4096).withTracing(t).start()) {
            for (int i = 0; i < 5; i++) {
                assertEquals(404, get(s, "/v1/runs/x", Map.of("Authorization", "Bearer sekret")).statusCode());
            }
            until(() -> t.failed() >= 5);
        }
        assertEquals(1, warnings.size(), "one warning a minute, not one per span");
        for (String w : warnings) {
            assertFalse(w.contains("URLSECRET") || w.contains("HEADERSECRET") || w.contains("collector.internal"), w);
        }
    }

    @Test
    void aFullQueueDropsSpansInsteadOfBlocking() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        OtlpTraces t = new OtlpTraces(URI.create("http://127.0.0.1:1/v1/traces"), Map.of(), "Demo", null, (u, h, b) -> {
            release.await();
            return 200;
        }, null);
        long t0 = System.nanoTime();
        for (int i = 0; i < OtlpTraces.QUEUE * 3; i++) {
            t.record(null, null, "GET", "/v1/release", 200, 1, 2, "r");
        }
        assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - t0) < 2, "recording never waits for the collector");
        assertTrue(t.dropped() > 0, "overflow is counted");
        release.countDown();
        t.close();
    }

    @Test
    void theEnvironmentIsReadStrictlyAndNeverEchoed() {
        assertNull(OtlpTraces.fromEnv(Map.<String, String>of()::get, "Demo", null, null), "off unless an endpoint is set");
        assertNull(OtlpTraces.fromEnv(Map.of("OTEL_EXPORTER_OTLP_ENDPOINT", "http://c:4318", "OTEL_SDK_DISABLED", "true")::get, "Demo", null, null));

        assertEquals(URI.create("http://c:4318/v1/traces"), OtlpTraces.endpointUri("http://c:4318", true, "V"));
        assertEquals(URI.create("https://c/otlp/v1/traces"), OtlpTraces.endpointUri("https://c/otlp/", true, "V"));
        assertEquals(URI.create("https://c/custom"), OtlpTraces.endpointUri("https://c/custom", false, "V"));

        var e = assertThrows(IllegalStateException.class, () -> OtlpTraces.endpointUri("http://user:PASSWORD@c:4318", true, "OTEL_EXPORTER_OTLP_ENDPOINT"));
        assertTrue(e.getMessage().contains("OTEL_EXPORTER_OTLP_ENDPOINT") && !e.getMessage().contains("PASSWORD"), e.getMessage());
        assertThrows(IllegalStateException.class, () -> OtlpTraces.endpointUri("ftp://c", true, "V"));
        assertThrows(IllegalStateException.class, () -> OtlpTraces.endpointUri("not a url", true, "V"));

        e = assertThrows(IllegalStateException.class, () -> OtlpTraces.fromEnv(
                Map.of("OTEL_EXPORTER_OTLP_ENDPOINT", "http://c:4318", "OTEL_EXPORTER_OTLP_PROTOCOL", "grpc")::get, "Demo", null, null));
        assertTrue(e.getMessage().contains("http/json"));

        assertEquals(Map.of("a", "1", "b", "x=y"), OtlpTraces.parseHeaders("a=1, b=x=y"));
        e = assertThrows(IllegalStateException.class, () -> OtlpTraces.parseHeaders("token-without-equals-TOKENVALUE"));
        assertFalse(e.getMessage().contains("TOKENVALUE"));
    }

    @Test
    void routeTemplatesNeverHoldAnIdOrToken() {
        assertEquals("/v1/runs", HttpService.spanRoute("/v1/runs"));
        assertEquals("/v1/runs/{id}", HttpService.spanRoute("/v1/runs/abc"));
        assertEquals("/v1/runs/{id}/cancel", HttpService.spanRoute("/v1/runs/abc/cancel"));
        assertEquals("/v1/agents/{id}/chat", HttpService.spanRoute("/v1/agents/support/chat"));
        assertEquals("/v1/processes/{id}/runs", HttpService.spanRoute("/v1/processes/order/runs"));
        assertEquals("/v1/tasks/{token}/complete", HttpService.spanRoute("/v1/tasks/SECRETTOKEN/complete"));
        assertEquals("/v1/files/{id}", HttpService.spanRoute("/v1/files/0123"));
        assertEquals("/hooks/{id}", HttpService.spanRoute("/hooks/stripe-secret-name"));
        assertEquals("/v1/other", HttpService.spanRoute("/v1/whatever/else"));
        assertEquals("/other", HttpService.spanRoute("/nope"));
        List<String> all = new ArrayList<>();
        for (String p : new String[] {"/v1/tasks/SECRETTOKEN", "/v1/tasks/SECRETTOKEN/other", "/v1/runs/abc/x/y"}) {
            all.add(HttpService.spanRoute(p));
        }
        for (String r : all) {
            assertFalse(r.contains("SECRETTOKEN") || r.contains("abc"), r);
        }
    }
}
