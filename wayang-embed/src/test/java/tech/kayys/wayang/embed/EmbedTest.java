package tech.kayys.wayang.embed;

import static org.junit.jupiter.api.Assertions.*;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.bpmn.ElementType;
import tech.kayys.wayang.bpmn.ProcessMaps;
import tech.kayys.wayang.bpmn.ProcessModel;
import tech.kayys.wayang.runtime.ServiceHandler;
import tech.kayys.wayang.runtime.json.Json;

class EmbedTest {

    /** start -> greet (service, with a secret and a setting) -> approve (user task) -> end */
    private static Map<String, Object> hello() {
        ProcessModel m = ProcessModel.builder("hello").name("Hello").start("s")
                .task("greet", ElementType.SERVICE_TASK, Map.of("connector", "greet", "inputs", Map.of("name", "person"),
                        "apiKey", "${secret:GREET_KEY}", "greeting", "${config:GREETING}"))
                .task("approve", ElementType.USER_TASK, Map.of("title", "Approve {{greet.text}}"))
                .end("e").flow("s", "greet").flow("greet", "approve").flow("approve", "e").build();
        return ProcessMaps.toMap(m);
    }

    private static Map<String, Object> simple() {
        ProcessModel m = ProcessModel.builder("simple").name("Simple").start("s")
                .task("greet", ElementType.SERVICE_TASK, Map.of("connector", "greet", "inputs", Map.of("name", "person")))
                .end("e").flow("s", "greet").flow("greet", "e").build();
        return ProcessMaps.toMap(m);
    }

    static String bundle(boolean published, List<String> requiredSecrets) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("format", "wayang.workspace");
        b.put("formatVersion", 1);
        b.put("project", Map.of("name", "Demo"));
        List<Object> defs = new ArrayList<>();
        defs.add(Map.of("kind", "PROCESS", "id", "hello", "publishedVersion", published ? 3 : 0, "document", hello()));
        defs.add(Map.of("kind", "PROCESS", "id", "simple", "publishedVersion", 1, "document", simple()));
        b.put("definitions", defs);
        b.put("config", Map.of("project", Map.of("GREETING", "Hi"), "tenant", Map.of("GREETING", "Yo", "OTHER", "x")));
        b.put("requires", Map.of("secrets", requiredSecrets, "externalSecrets", List.of(), "oauthConnections", List.of(), "config", List.of("GREETING")));
        b.put("integrity", Map.of("sha256", "abc123"));
        return Json.write(b);
    }

    private final List<Map<String, Object>> seen = new ArrayList<>();
    private final Map<String, ServiceHandler.Connector> connectors = Map.of("greet", new ServiceHandler.Connector() {
        @Override
        public Map<String, Object> call(Map<String, Object> in) {
            return call(Map.of(), in);
        }

        @Override
        public Map<String, Object> call(Map<String, Object> config, Map<String, Object> in) {
            seen.add(config);
            return Map.of("text", config.getOrDefault("greeting", "Hello") + " " + in.get("name"));
        }
    });

    private EmbeddedRuntime runtime(Map<String, String> env, Path secretsDir) {
        ReleaseBundle b = ReleaseBundle.parse(bundle(true, List.of("GREET_KEY")));
        return new EmbeddedRuntime(b, connectors, null, ReleaseSecrets.secrets(secretsDir, env::get), ReleaseSecrets.config(b.config(), env::get),
                Clock.systemUTC());
    }

    // ------------------------------------------------------------------ bundle

    @Test
    void theBundleIsParsedAndRefusedWhenItIsNotAReleaseOfPublishedVersions() {
        ReleaseBundle b = ReleaseBundle.parse(bundle(true, List.of("GREET_KEY")));
        assertEquals("Demo", b.name());
        assertEquals(2, b.definitions().size());
        assertEquals("abc123", b.sha256());
        assertEquals(List.of("GREET_KEY"), b.requiredSecrets());
        assertEquals("Hi", b.config().get("GREETING"), "the project's value wins over the tenant's");
        assertEquals("x", b.config().get("OTHER"));
        assertThrows(IllegalArgumentException.class, () -> ReleaseBundle.parse(bundle(false, List.of())), "a draft is not releasable");
        assertThrows(IllegalArgumentException.class, () -> ReleaseBundle.parse("{\"format\":\"other\",\"formatVersion\":1}"));
        assertThrows(IllegalArgumentException.class, () -> ReleaseBundle.parse("{\"format\":\"wayang.workspace\",\"formatVersion\":2}"));
        assertThrows(IllegalArgumentException.class, () -> ReleaseBundle.parse("nope"));
        assertThrows(IllegalArgumentException.class, () -> ReleaseBundle.parse("{\"format\":\"wayang.workspace\",\"formatVersion\":1,\"definitions\":[{\"kind\":\"PROCESS\"}]}"));
    }

    @Test
    void aProcessThatDoesNotCompileStopsTheReleaseAtStartup() {
        String bad = Json.write(Map.of("format", "wayang.workspace", "formatVersion", 1, "definitions",
                List.of(Map.of("kind", "PROCESS", "id", "broken", "publishedVersion", 1, "document", Map.of("id", "broken")))));
        assertThrows(IllegalArgumentException.class, () -> new EmbeddedRuntime(ReleaseBundle.parse(bad), Map.of(), null, null, null, Clock.systemUTC()));
    }

    // ------------------------------------------------------------------ runtime

    @Test
    void aRunUsesSecretsAndSettingsFromTheEnvironmentAndParksOnTheUserTask() {
        var rt = runtime(Map.of("WAYANG_SECRET_GREET_KEY", "k-123", "WAYANG_CONFIG_GREETING", "Hola"), null);
        var info = rt.start("hello", Map.of("person", "Ann"));
        assertEquals("WAITING", info.status());
        assertEquals("k-123", seen.get(0).get("apiKey"), "the connector got the real secret");
        assertEquals("Hola", seen.get(0).get("greeting"), "the environment overrides the bundled setting");
        assertFalse(Json.write(info.toMap()).contains("k-123"), "and the run never shows it");
        assertEquals(1, info.waiting().size());
        assertTrue(info.variables().keySet().stream().noneMatch(k -> k.startsWith("wayang.")), "internal variables stay internal");
        String token = (String) info.waiting().get(0).get("token");
        assertEquals("Approve Hola Ann", info.waiting().get(0).get("title"));
        assertTrue(rt.completeWait(token, Map.of("approved", true)));
        assertEquals("COMPLETED", rt.get(info.id()).orElseThrow().status());
        assertFalse(rt.completeWait(token, Map.of()), "a task completes once");
    }

    @Test
    void theBundledSettingIsTheFallbackAndAMissingSecretFailsTheRunWithoutShowingAnything() {
        var rt = runtime(Map.of(), null);
        assertEquals(List.of("GREET_KEY"), rt.missingSecrets());
        var info = rt.start("hello", Map.of("person", "Ann"));
        assertEquals("FAILED", info.status());
        assertNotNull(info.error());
        rt = runtime(Map.of("WAYANG_SECRET_GREET_KEY", "k"), null);
        assertTrue(rt.missingSecrets().isEmpty());
        rt.start("hello", Map.of("person", "Bo"));
        assertEquals("Hi", seen.get(seen.size() - 1).get("greeting"));
    }

    @Test
    void callersCannotSpoofTheTenantOrProcessVariablesAndUnknownProcessesAreRefused() {
        var rt = runtime(Map.of("WAYANG_SECRET_GREET_KEY", "k"), null);
        var info = rt.start("simple", Map.of("person", "Ann", "wayang.tenant", "evil", "wayang.process", "evil"));
        assertEquals("COMPLETED", info.status());
        assertThrows(IllegalArgumentException.class, () -> rt.start("nope", Map.of()));
        assertEquals(List.of("hello", "simple"), List.copyOf(rt.processIds()));
        assertEquals(3, rt.version("hello"));
    }

    @Test
    void runsAreListedNewestFirstAndOnlyAParkedRunCanBeCancelled() {
        var rt = runtime(Map.of("WAYANG_SECRET_GREET_KEY", "k"), null);
        var a = rt.start("simple", Map.of("person", "A"));
        var b = rt.start("hello", Map.of("person", "B"));
        assertEquals(List.of(b.id(), a.id()), rt.list(null, 10).stream().map(EmbeddedRuntime.RunInfo::id).toList());
        assertEquals(List.of(a.id()), rt.list("simple", 10).stream().map(EmbeddedRuntime.RunInfo::id).toList());
        assertEquals(1, rt.list(null, 1).size());
        assertFalse(rt.cancel(a.id()));
        assertTrue(rt.cancel(b.id()));
        assertEquals("CANCELLED", rt.get(b.id()).orElseThrow().status());
        assertFalse(rt.completeWait((String) b.waiting().get(0).get("token"), Map.of()), "a cancelled task cannot be completed");
        assertFalse(rt.cancel("unknown"));
    }

    // ------------------------------------------------------------------ secrets

    @Test
    void secretsComeFromAFileFirstThenTheEnvironmentAndNeverFromOutsideTheDirectory() throws Exception {
        Path d = Files.createTempDirectory("sec");
        Files.writeString(d.resolve("FROM_FILE"), "file-value\n");
        Files.writeString(d.resolve("BOTH"), "from-file");
        Path outside = Files.createTempFile("out", ".txt");
        Files.writeString(outside, "leak");
        Files.createSymbolicLink(d.resolve("ESC"), outside);
        Map<String, String> env = Map.of("WAYANG_SECRET_BOTH", "from-env", "WAYANG_SECRET_ONLY_ENV", "e", "WAYANG_SECRET_A_B_C", "dots");
        var s = ReleaseSecrets.secrets(d, env::get);
        assertEquals("file-value", s.resolve("release", "FROM_FILE"));
        assertEquals("from-file", s.resolve("release", "BOTH"));
        assertEquals("e", s.resolve("release", "ONLY_ENV"));
        assertEquals("dots", s.resolve("release", "a.b-c"), "dots and dashes become underscores in the variable name");
        assertNull(s.resolve("release", "ESC"));
        assertNull(s.resolve("release", "../x"));
        assertNull(s.resolve("release", "vault.X"));
        assertNull(s.resolve("release", "aws.X"));
        assertNull(s.resolve("release", "NOPE"));
        assertNull(ReleaseSecrets.secrets(null, Map.of("WAYANG_SECRET_E", "")::get).resolve("release", "E"), "empty is missing");
        assertEquals("override", ReleaseSecrets.config(Map.of("K", "bundled"), Map.of("WAYANG_CONFIG_K", "override")::get).resolve("release", "p", "K"));
        assertNull(ReleaseSecrets.config(Map.of(), k -> null).resolve("release", "p", "bad name"));
    }

    // ------------------------------------------------------------------ HTTP

    private record Resp(int status, Map<String, Object> body, String raw) {
    }

    @SuppressWarnings("unchecked")
    private static Resp call(HttpService s, String method, String path, String key, String ct, String body) throws Exception {
        HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + s.port() + path))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (key != null) {
            rb.header("Authorization", "Bearer " + key);
        }
        if (ct != null) {
            rb.header("Content-Type", ct);
        }
        HttpResponse<String> r = HttpClient.newHttpClient().send(rb.build(), HttpResponse.BodyHandlers.ofString());
        Object o = r.body().isEmpty() ? Map.of() : Json.read(r.body());
        return new Resp(r.statusCode(), o instanceof Map ? (Map<String, Object>) o : Map.of(), r.body());
    }

    @Test
    void aTaskThatIsBeingRestoredAfterARestartIsAskedToRetryNotNotFound() throws Exception {
        var real = runtime(Map.of("WAYANG_SECRET_GREET_KEY", "k"), null);
        String restoring = "11111111-2222-3333-4444-555555555555";
        // an engine that lists the ticket but cannot complete its task yet, as a release is just after a restart under redispatch
        ReleaseEngine engine = (ReleaseEngine) java.lang.reflect.Proxy.newProxyInstance(ReleaseEngine.class.getClassLoader(),
                new Class<?>[] { ReleaseEngine.class }, (proxy, method, args) -> {
                    if (method.getName().equals("completeWait") && restoring.equals(args[0])) {
                        return false;
                    }
                    if (method.getName().equals("isRestoring")) {
                        return restoring.equals(args[0]);
                    }
                    try {
                        return method.invoke(real, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
        try (var s = new HttpService(engine, "sekret", new InetSocketAddress("127.0.0.1", 0), 4096).start()) {
            HttpResponse<String> r = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + s.port() + "/v1/tasks/" + restoring + "/complete"))
                            .header("Authorization", "Bearer sekret").header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString("{}")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(409, r.statusCode(), r.body());
            assertEquals("2", r.headers().firstValue("Retry-After").orElse(null));
            assertTrue(r.body().contains("try again"), r.body());
            // a token nobody knows is still plainly not found
            assertEquals(404, call(s, "POST", "/v1/tasks/99999999-2222-3333-4444-555555555555/complete", "sekret", "application/json", "{}").status());
        }
    }

    @Test
    void theServiceRunsProcessesBehindAnApiKey() throws Exception {
        var rt = runtime(Map.of("WAYANG_SECRET_GREET_KEY", "k"), null);
        try (var s = new HttpService(rt, "sekret", new InetSocketAddress("127.0.0.1", 0), 4096).start()) {
            assertEquals(200, call(s, "GET", "/healthz", null, null, null).status());
            assertEquals(200, call(s, "GET", "/readyz", null, null, null).status());
            assertEquals(401, call(s, "GET", "/v1/release", null, null, null).status());
            assertEquals(401, call(s, "GET", "/v1/release", "wrong", null, null).status());
            Resp rel = call(s, "GET", "/v1/release", "sekret", null, null);
            assertEquals(200, rel.status());
            assertEquals("abc123", rel.body().get("bundleSha256"), "the engine's bundle, not the resource file's");
            assertEquals(List.of(), rel.body().get("agents"));
            assertEquals("c1", rel.body().get("componentLockSha256"));
            assertEquals("0.0.1", rel.body().get("wayangVersion"));
            assertEquals(List.of("http"), rel.body().get("connectors"));
            assertFalse(rel.body().containsKey("secretsLike"), "only the listed identity fields are exposed");

            Resp r = call(s, "POST", "/v1/processes/hello/runs", "sekret", "application/json", "{\"input\":{\"person\":\"Ann\"}}");
            assertEquals(201, r.status(), r.raw());
            assertEquals("WAITING", r.body().get("status"));
            String id = (String) r.body().get("id");
            String token = (String) ((Map<?, ?>) ((List<?>) r.body().get("waiting")).get(0)).get("token");
            assertEquals(200, call(s, "GET", "/v1/runs/" + id, "sekret", null, null).status());
            assertEquals(404, call(s, "GET", "/v1/runs/nope", "sekret", null, null).status());
            assertEquals(1, ((List<?>) call(s, "GET", "/v1/runs?processId=hello&limit=5", "sekret", null, null).body().get("runs")).size());
            Resp done = call(s, "POST", "/v1/tasks/" + token + "/complete", "sekret", "application/json", "{\"outputs\":{\"ok\":true}}");
            assertEquals(200, done.status());
            assertEquals("COMPLETED", call(s, "GET", "/v1/runs/" + id, "sekret", null, null).body().get("status"));
            assertEquals(404, call(s, "POST", "/v1/tasks/" + token + "/complete", "sekret", "application/json", "{}").status());
            assertFalse(r.raw().contains("\"k\""));
        }
    }

    @Test
    void theServiceRefusesBadRequestsWithoutLeakingInternals() throws Exception {
        var rt = runtime(Map.of(), null);
        try (var s = new HttpService(rt, "sekret", new InetSocketAddress("127.0.0.1", 0), 2048).start()) {
            assertEquals(503, call(s, "GET", "/readyz", null, null, null).status(), "a missing secret means not ready");
            assertEquals(1, call(s, "GET", "/readyz", null, null, null).body().get("missingSecrets") instanceof Number n ? n.intValue() : -1);
            assertEquals(404, call(s, "POST", "/v1/processes/nope/runs", "sekret", "application/json", "{}").status());
            assertEquals(400, call(s, "POST", "/v1/processes/hello%20x/runs", "sekret", "application/json", "{}").status());
            assertEquals(400, call(s, "POST", "/v1/processes/hello/runs", "sekret", "application/json", "{bad").status());
            assertEquals(400, call(s, "POST", "/v1/processes/hello/runs", "sekret", "application/json", "[1]").status());
            assertEquals(400, call(s, "POST", "/v1/processes/hello/runs", "sekret", "application/json", "{\"input\":5}").status());
            assertEquals(415, call(s, "POST", "/v1/processes/hello/runs", "sekret", "text/plain", "{}").status());
            assertEquals(413, call(s, "POST", "/v1/processes/hello/runs", "sekret", "application/json", "{\"input\":{\"x\":\"" + "a".repeat(3000) + "\"}}").status());
            assertEquals(405, call(s, "DELETE", "/v1/runs/x", "sekret", null, null).status());
            assertEquals(405, call(s, "GET", "/v1/processes/hello/runs", "sekret", null, null).status());
            assertEquals(404, call(s, "GET", "/etc/passwd", "sekret", null, null).status());
            assertEquals(400, call(s, "GET", "/v1/runs?limit=abc", "sekret", null, null).status());
            assertEquals(409, call(s, "POST", "/v1/runs/x/cancel", "sekret", null, null).status());
            // a failing run is a normal 201 with FAILED status and a message, never a stack trace
            Resp r = call(s, "POST", "/v1/processes/hello/runs", "sekret", "application/json", "{\"input\":{\"person\":\"A\"}}");
            assertEquals("FAILED", r.body().get("status"));
            assertFalse(r.raw().contains("at tech.kayys"));
        }
    }

    @Test
    void withoutAKeyTheServiceOnlyStartsOnLoopback() throws Exception {
        var rt = runtime(Map.of("WAYANG_SECRET_GREET_KEY", "k"), null);
        assertThrows(IllegalStateException.class, () -> new HttpService(rt, null, new InetSocketAddress("0.0.0.0", 0), 4096));
        assertThrows(IllegalStateException.class, () -> new HttpService(rt, "  ", new InetSocketAddress("0.0.0.0", 0), 4096));
        try (var s = new HttpService(rt, null, new InetSocketAddress("127.0.0.1", 0), 4096).start()) {
            assertEquals(200, call(s, "GET", "/v1/release", null, null, null).status(), "no key configured: loopback is open");
        }
        assertDoesNotThrow(() -> new HttpService(rt, "k", new InetSocketAddress("0.0.0.0", 0), 4096));
    }

    // ------------------------------------------------------------------ CLI

    @Test
    void theCliRefusesAnInputFileOverOneMegabyteAndReadsASmallOne(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        var rt = runtime(Map.of("WAYANG_SECRET_GREET_KEY", "k"), null);
        var out = new java.io.ByteArrayOutputStream();
        var err = new java.io.ByteArrayOutputStream();
        var po = new java.io.PrintStream(out);
        var pe = new java.io.PrintStream(err);
        java.nio.file.Path big = dir.resolve("big.json");
        java.nio.file.Files.write(big, new byte[1_000_001]);
        assertEquals(64, Cli.run(new String[] { "run", "simple", "--input", big.toString() }, rt, k -> null, new java.io.ByteArrayInputStream(new byte[0]), po, pe));
        assertTrue(err.toString().contains("larger than 1 MB"), err.toString());
        java.nio.file.Path small = dir.resolve("small.json");
        java.nio.file.Files.writeString(small, "{\"person\":\"Cy\"}");
        assertEquals(0, Cli.run(new String[] { "run", "simple", "--input", small.toString() }, rt, k -> null, new java.io.ByteArrayInputStream(new byte[0]), po, pe));
        assertEquals(1_000_001, Cli.readAtMost(big, 1_000_001).length);
        assertEquals(10, Cli.readAtMost(big, 10).length, "never reads past the limit");
    }

    @Test
    void theCliRunsOnceAndReportsWithExitCodes() throws Exception {
        var rt = runtime(Map.of("WAYANG_SECRET_GREET_KEY", "k"), null);
        var out = new java.io.ByteArrayOutputStream();
        var err = new java.io.ByteArrayOutputStream();
        var po = new java.io.PrintStream(out);
        var pe = new java.io.PrintStream(err);
        java.io.InputStream in = new java.io.ByteArrayInputStream("{\"person\":\"Cy\"}".getBytes());
        assertEquals(0, Cli.run(new String[] { "run", "simple", "--input", "-" }, rt, k -> null, in, po, pe));
        assertTrue(out.toString().contains("\"status\":\"COMPLETED\""));
        assertTrue(out.toString().contains("Hi Cy") || out.toString().contains("Hello Cy"));
        out.reset();
        assertEquals(2, Cli.run(new String[] { "run", "hello", "--input", "-" }, rt, k -> null, new java.io.ByteArrayInputStream("{\"person\":\"D\"}".getBytes()), po, pe));
        assertTrue(out.toString().contains("WAITING"));
        assertEquals(64, Cli.run(new String[] { "run", "nope" }, rt, k -> null, in, po, pe));
        assertEquals(64, Cli.run(new String[] { "bogus" }, rt, k -> null, in, po, pe));
        assertEquals(64, Cli.run(new String[0], rt, k -> null, in, po, pe));
        assertEquals(64, Cli.run(new String[] { "run", "simple", "--input", "-", "--wait-seconds", "x" }, rt, k -> null, in, po, pe));
        assertEquals(0, Cli.run(new String[] { "check" }, rt, k -> null, in, po, pe));
        assertEquals(1, Cli.run(new String[] { "check" }, runtime(Map.of(), null), k -> null, in, po, pe));
        assertEquals(0, Cli.run(new String[] { "info" }, rt, k -> null, in, po, pe));
        assertEquals(64, Cli.run(new String[] { "serve" }, rt, k -> k.equals("WAYANG_PORT") ? "x" : null, in, po, pe), "a bad port is a usage error");
        assertEquals(64, Cli.run(new String[] { "serve" }, rt, k -> null, in, po, pe), "0.0.0.0 without a key is refused");
    }

    private static String sweepBundle(String sweepTo) {
        Map<String, Object> collect = Map.of("type", "collect", "key", "'all'", "size", 3, "timeoutSeconds", 60, "sweepTo", sweepTo);
        Map<String, Object> orders = Map.of("id", "orders", "name", "Orders", "elements", List.of(Map.of("id", "s", "type", "START_EVENT"),
                Map.of("id", "gather", "type", "EIP_TASK", "config", Map.of("message", "order", "pipeline", Map.of("steps", List.of(collect)))),
                Map.of("id", "e", "type", "END_EVENT")),
                "flows", List.of(Map.of("id", "f1", "source", "s", "target", "gather"), Map.of("id", "f2", "source", "gather", "target", "e")));
        Map<String, Object> late = Map.of("id", "late", "name", "Late", "elements", List.of(Map.of("id", "s", "type", "START_EVENT"),
                Map.of("id", "look", "type", "USER_TASK", "config", Map.of("title", "Look")), Map.of("id", "e", "type", "END_EVENT")),
                "flows", List.of(Map.of("id", "f1", "source", "s", "target", "look"), Map.of("id", "f2", "source", "look", "target", "e")));
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("format", "wayang.workspace");
        b.put("formatVersion", 1);
        b.put("project", Map.of("name", "Sweep"));
        b.put("definitions", List.of(Map.of("kind", "PROCESS", "id", "orders", "publishedVersion", 1, "document", orders),
                Map.of("kind", "PROCESS", "id", "late", "publishedVersion", 1, "document", late)));
        b.put("config", Map.of());
        b.put("requires", Map.of("secrets", List.of(), "externalSecrets", List.of(), "oauthConnections", List.of(), "config", List.of()));
        b.put("integrity", Map.of("sha256", "abc123"));
        return Json.write(b);
    }

    @Test
    void aCollectGroupPastItsDeadlineStartsTheLateProcessOnTheServiceTick() {
        var rt = new EmbeddedRuntime(ReleaseBundle.parse(sweepBundle("late")), Map.of(), null, null, null,
                Clock.offset(Clock.systemUTC(), java.time.Duration.ofSeconds(120)));
        rt.start("orders", Map.of("order", "o-1"));
        rt.start("orders", Map.of("order", "o-2"));
        assertTrue(rt.list("late", 10).isEmpty());
        assertEquals(1, rt.fireDueTimers());
        var late = rt.list("late", 10);
        assertEquals(1, late.size());
        assertEquals("WAITING", late.get(0).status());
        var agg = (Map<?, ?>) late.get(0).variables().get("aggregate");
        assertEquals(List.of("o-1", "o-2"), agg.get("bodies"));
        assertEquals(Boolean.TRUE, agg.get("incomplete"));
        assertEquals(0, rt.fireDueTimers(), "a swept group is not started twice");
    }

    @Test
    void aSweepToAProcessTheReleaseDoesNotCarryIsRefusedWhenTheBundleLoads() {
        var e = assertThrows(IllegalArgumentException.class, () -> ReleaseBundle.parse(sweepBundle("nowhere")));
        assertTrue(e.getMessage().contains("nowhere"), e.getMessage());
    }

    private static java.net.http.HttpResponse<String> raw(HttpService s, String path, String key, String requestId) throws Exception {
        HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + s.port() + path));
        if (key != null) {
            rb.header("Authorization", "Bearer " + key);
        }
        if (requestId != null) {
            rb.header("X-Request-Id", requestId);
        }
        return HttpClient.newHttpClient().send(rb.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void everyResponseCarriesARequestIdAndTheAccessLogHoldsNoQueryOrSecret() throws Exception {
        var rt = runtime(Map.of("WAYANG_SECRET_GREET_KEY", "k"), null);
        var lines = new java.util.concurrent.CopyOnWriteArrayList<String>();
        try (var s = new HttpService(rt, "sekret", new InetSocketAddress("127.0.0.1", 0), 4096).withLog(lines::add).start()) {
            var echoed = raw(s, "/v1/release?token=SUPERSECRET", "sekret", "trace-42");
            assertEquals("trace-42", echoed.headers().firstValue("X-Request-Id").orElse(""));
            var generated = raw(s, "/v1/release", "sekret", "bad id with spaces");
            assertTrue(generated.headers().firstValue("X-Request-Id").orElse("").matches("[0-9a-f-]{36}"), "an unsafe id is replaced");
            assertEquals(401, raw(s, "/v1/release", "wrong", null).statusCode());
            raw(s, "/healthz", null, null);
            var all = String.join("\n", lines);
            assertTrue(all.contains("\"requestId\":\"trace-42\"") && all.contains("\"status\":200") && all.contains("\"status\":401"), all);
            assertFalse(all.contains("SUPERSECRET") || all.contains("sekret") || all.contains("token="), "no query, key or credential in the log: " + all);
            assertFalse(all.contains("healthz"), "probes are not logged");
        }
    }

    @Test
    void metricsNeedTheApiKeyAndHaveBoundedLabels() throws Exception {
        var rt = runtime(Map.of("WAYANG_SECRET_GREET_KEY", "k"), null);
        try (var s = new HttpService(rt, "sekret", new InetSocketAddress("127.0.0.1", 0), 4096).start()) {
            assertEquals(401, raw(s, "/metrics", null, null).statusCode());
            raw(s, "/v1/release", "sekret", null);
            for (String junk : new String[] {"/v1/zz-attacker-1", "/nope/attacker-2", "/hooks/attacker-3"}) {
                raw(s, junk, "sekret", null);
            }
            var r = raw(s, "/metrics", "sekret", null);
            assertEquals(200, r.statusCode());
            assertTrue(r.headers().firstValue("Content-Type").orElse("").startsWith("text/plain; version=0.0.4"));
            String b = r.body();
            assertTrue(b.contains("wayang_http_requests_total{route=\"v1_release\",method=\"GET\",code=\"2xx\"} 1"), b);
            assertTrue(b.contains("route=\"v1_other\"") && b.contains("route=\"other\"") && b.contains("route=\"hooks\""), b);
            assertFalse(b.contains("attacker"), "paths never become labels");
            assertTrue(b.contains("wayang_http_request_duration_seconds_bucket{route=\"v1_release\",le=\"+Inf\"} 1"), b);
            assertTrue(b.contains("wayang_ready 1") && b.contains("wayang_draining 0") && b.contains("wayang_build_info{"), b);
            assertFalse(b.contains("sekret") || b.contains("WAYANG_SECRET"), "no key or secret names");
        }
    }

    @Test
    void aDrainingServiceReportsNotReadyKeepsLivenessAndRefusesNewWork() throws Exception {
        var rt = runtime(Map.of("WAYANG_SECRET_GREET_KEY", "k"), null);
        try (var s = new HttpService(rt, "sekret", new InetSocketAddress("127.0.0.1", 0), 4096).start()) {
            assertEquals(200, raw(s, "/readyz", null, null).statusCode());
            s.beginDrain();
            var ready = raw(s, "/readyz", null, null);
            assertEquals(503, ready.statusCode());
            assertTrue(ready.body().contains("\"draining\":true"), ready.body());
            assertEquals(200, raw(s, "/healthz", null, null).statusCode(), "liveness must not fail during a drain");
            var refused = raw(s, "/v1/release", "sekret", null);
            assertEquals(503, refused.statusCode());
            assertEquals("1", refused.headers().firstValue("Retry-After").orElse(""));
            assertEquals(503, raw(s, "/hooks/any", null, null).statusCode());
        }
    }

    @Test
    void closeReturnsPromptlyWhenNothingIsInFlight() throws Exception {
        var rt = runtime(Map.of("WAYANG_SECRET_GREET_KEY", "k"), null);
        var s = new HttpService(rt, "sekret", new InetSocketAddress("127.0.0.1", 0), 4096).withShutdownGrace(java.time.Duration.ofSeconds(30)).start();
        long t0 = System.nanoTime();
        s.close();
        assertTrue((System.nanoTime() - t0) / 1_000_000 < 3000, "no waiting for the grace period when idle");
    }

    @Test
    void auditLinesNameTheActionAndRunButNeverInputsOrTaskTokens() throws Exception {
        var rt = runtime(Map.of("WAYANG_SECRET_GREET_KEY", "k"), null);
        var lines = new java.util.concurrent.CopyOnWriteArrayList<String>();
        try (var s = new HttpService(rt, "sekret", new InetSocketAddress("127.0.0.1", 0), 4096).withLog(lines::add).start()) {
            var req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + s.port() + "/v1/processes/hello/runs"))
                    .header("Authorization", "Bearer sekret").header("Content-Type", "application/json")
                    .header("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01").header("X-Request-Id", "req-1")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"input\":{\"person\":\"PRIVATE-NAME\"}}")).build();
            var r = HttpClient.newHttpClient().send(req, HttpResponse.BodyHandlers.ofString());
            assertEquals(201, r.statusCode());
            @SuppressWarnings("unchecked")
            var run = (Map<String, Object>) Json.read(r.body());
            String token = (String) ((Map<?, ?>) ((List<?>) run.get("waiting")).get(0)).get("token");
            assertEquals(200, call(s, "POST", "/v1/tasks/" + token + "/complete", "sekret", "application/json", "{\"outputs\":{\"secret\":\"PRIVATE-OUT\"}}").status());
            assertEquals(404, call(s, "POST", "/v1/processes/nope/runs", "sekret", "application/json", "{}").status());
            var all = String.join("\n", lines);
            assertTrue(all.contains("\"msg\":\"audit\"") && all.contains("\"action\":\"run.start\"") && all.contains("\"processId\":\"hello\"")
                    && all.contains("\"runId\":\"" + run.get("id") + "\"") && all.contains("\"action\":\"task.complete\""), all);
            assertTrue(all.contains("\"requestId\":\"req-1\"") && all.contains("\"traceId\":\"4bf92f3577b34da6a3ce929d0e0e4736\""), all);
            assertEquals(2, all.lines().filter(l -> l.contains("\"msg\":\"audit\"")).count(), "a failed start (404) is not audited as a start");
            assertFalse(all.contains("PRIVATE") || all.contains(token) || all.contains("sekret"), "no input, output, task token or key: " + all);
        }
    }

    @Test
    void theAccessLogKeepsTaskTokensAndWebhookNamesOut() {
        assertEquals("/v1/tasks/{token}/complete", HttpService.logPath("/v1/tasks/1cb8fc43-7329/complete"));
        assertEquals("/v1/tasks/{token}", HttpService.logPath("/v1/tasks/1cb8fc43-7329"));
        assertEquals("/hooks/{hook}", HttpService.logPath("/hooks/orders-secret-name"));
        assertEquals("/v1/processes/hello/runs", HttpService.logPath("/v1/processes/hello/runs"));
        assertEquals("/v1/tasks", HttpService.logPath("/v1/tasks"));
        assertEquals(200, HttpService.logPath("/v1/" + "x".repeat(500)).length());
    }

    @Test
    void aMalformedOrAllZeroTraceparentIsIgnored() throws Exception {
        var rt = runtime(Map.of("WAYANG_SECRET_GREET_KEY", "k"), null);
        var lines = new java.util.concurrent.CopyOnWriteArrayList<String>();
        try (var s = new HttpService(rt, "sekret", new InetSocketAddress("127.0.0.1", 0), 4096).withLog(lines::add).start()) {
            for (String bad : new String[] {"garbage", "00-" + "0".repeat(32) + "-00f067aa0ba902b7-01", "00-4BF92F3577B34DA6A3CE929D0E0E4736-00f067aa0ba902b7-01"}) {
                HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + s.port() + "/v1/release"))
                        .header("Authorization", "Bearer sekret").header("traceparent", bad).build(), HttpResponse.BodyHandlers.ofString());
            }
            assertFalse(String.join("\n", lines).contains("traceId"));
        }
    }

    @Test
    void theRateLimitAppliesToAuthorisedV1RequestsOnly() throws Exception {
        var rt = runtime(Map.of("WAYANG_SECRET_GREET_KEY", "k"), null);
        long[] now = {0};
        try (var s = new HttpService(rt, "sekret", new InetSocketAddress("127.0.0.1", 0), 4096).withRateLimiter(new RateLimiter(2, () -> now[0])).start()) {
            assertEquals(200, raw(s, "/v1/release", "sekret", null).statusCode());
            assertEquals(200, raw(s, "/v1/release", "sekret", null).statusCode());
            for (int i = 0; i < 5; i++) {
                assertEquals(401, raw(s, "/v1/release", "wrong", null).statusCode(), "bad keys neither pass nor use the budget");
            }
            var limited = raw(s, "/v1/release", "sekret", null);
            assertEquals(429, limited.statusCode());
            assertEquals("30", limited.headers().firstValue("Retry-After").orElse(""), "one token at 2/min is 30 seconds away");
            assertEquals(200, raw(s, "/healthz", null, null).statusCode(), "probes are never limited");
            assertEquals(200, raw(s, "/metrics", "sekret", null).statusCode(), "metrics are not limited");
            now[0] += 31_000_000_000L;
            assertEquals(200, raw(s, "/v1/release", "sekret", null).statusCode(), "the bucket refills");
        }
    }

    @Test
    void theRateLimiterBurstsRefillsAndRejectsNonsense() {
        long[] now = {0};
        var l = new RateLimiter(60, () -> now[0]); // one a second
        for (int i = 0; i < 60; i++) {
            assertEquals(0, l.tryAcquire(), "burst " + i);
        }
        assertEquals(1, l.tryAcquire());
        now[0] += 1_000_000_000L;
        assertEquals(0, l.tryAcquire());
        assertEquals(1, l.tryAcquire());
        now[0] += 3_600_000_000_000L; // an hour later: capped at the burst, not 3600
        int ok = 0;
        while (l.tryAcquire() == 0) {
            ok++;
        }
        assertEquals(60, ok);
        assertThrows(IllegalArgumentException.class, () -> new RateLimiter(0, () -> 0));
    }
}
