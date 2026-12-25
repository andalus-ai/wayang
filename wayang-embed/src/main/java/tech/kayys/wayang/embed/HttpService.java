package tech.kayys.wayang.embed;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tech.kayys.wayang.runtime.json.Json;

/**
 * The release as a small HTTP service (JDK {@code HttpServer}, no framework). One tenant, one API key.
 *
 * <pre>
 * GET  /healthz                      liveness (no auth)
 * GET  /readyz                       200 when every secret the release needs is present, else 503 (no auth, counts only)
 * GET  /v1/release                   what this release is: project, processes and versions, bundle hash, missing secret names
 * GET  /v1/agents                   the agents that can be talked to directly
 * POST /v1/agents/{id}/chat          {"message": "...", "chatId": "..."} -> {agent, chatId, reply, runId, status}; with Accept: text/event-stream, events delta/done/error
 * POST /v1/processes/{id}/runs       {"input": {...}}  -> the run (201), possibly WAITING with a task token
 * GET  /v1/runs[?processId=&amp;limit=]  newest first
 * GET  /v1/runs/{id}
 * GET  /v1/triggers                  what each trigger is doing (no configuration)
 * GET  /v1/ratings                   thumbs up and down on chat replies, counted per trigger (no chat ids, no text)
 * GET|POST /hooks/{id}               a webhook trigger; no API key: authenticated by its shared secret or provider signature
 * GET|POST /approve                  a signed approval link from an email (GET shows a confirm page, POST answers once); no API key: the signature is the authentication
 * POST /v1/files?name=..[&ttlDays=..]  the raw bytes (at most 8 MiB) -> {fileId, ...}; only when the release has file storage
 * GET  /v1/files                     the files of this release
 * GET  /v1/files/{id}                the bytes (at most 8 MiB), as an attachment
 * DELETE /v1/files/{id}
 * POST /v1/runs/{id}/cancel          a parked run only
 * POST /v1/tasks/{token}/complete    {"outputs": {...}}
 * </pre>
 *
 * Everything under {@code /v1} needs {@code Authorization: Bearer <key>}. Without a key the service starts only on a loopback
 * address. Bodies are capped, errors carry a message and never a stack trace, and the key is compared in constant time.
 */
public final class HttpService implements AutoCloseable {

    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_.-]{1,100}");
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{1,200}");

    private final ReleaseEngine rt;
    private final byte[] keyDigest;
    private final InetSocketAddress bind;
    private final int maxBody;
    private HttpServer server;
    private ScheduledExecutorService ticker;
    private ThreadPoolExecutor pool;
    private ReleaseTriggers triggers; // nullable
    private final ServiceMetrics metrics = new ServiceMetrics();
    private final java.util.concurrent.atomic.AtomicInteger inFlight = new java.util.concurrent.atomic.AtomicInteger();
    private volatile boolean draining;
    private java.util.function.Consumer<String> logger; // nullable: no log
    private java.time.Duration grace = java.time.Duration.ofSeconds(20);
    private RateLimiter limiter; // nullable: no limit
    private OtlpTraces tracer; // nullable: no trace export
    private static final java.util.regex.Pattern TRACEPARENT = java.util.regex.Pattern.compile("00-([0-9a-f]{32})-([0-9a-f]{16})-([0-9a-f]{2})");
    private static final java.util.regex.Pattern REQUEST_ID = java.util.regex.Pattern.compile("[A-Za-z0-9._-]{1,64}");

    /** @param apiKey null or blank means no authentication (loopback only) */
    public HttpService(ReleaseEngine rt, String apiKey, InetSocketAddress bind, int maxBodyBytes) {
        this.rt = rt;
        this.bind = bind;
        this.maxBody = Math.max(1024, maxBodyBytes);
        this.keyDigest = apiKey == null || apiKey.isBlank() ? null : sha256(apiKey.strip());
        if (keyDigest == null && !bind.getAddress().isLoopbackAddress()) {
            throw new IllegalStateException("Refusing to listen on " + bind.getAddress().getHostAddress()
                    + " without an API key: set WAYANG_API_KEY (or WAYANG_BIND=127.0.0.1 to keep it local)");
        }
    }

    /** Exports one span per request (not the probes) to an OpenTelemetry collector; see {@link OtlpTraces}. Closed with the service. */
    HttpService withTracing(OtlpTraces t) {
        this.tracer = t;
        return this;
    }

    /** Serves the release's webhook routes under {@code /hooks/<id>} and starts its poll loops. Call before {@link #start()}. */
    public HttpService withTriggers(ReleaseTriggers t) {
        this.triggers = t;
        return this;
    }

    /**
     * One JSON line per request (and per error) to {@code sink}: time, request id, method, path without query, status and duration.
     * Never the query, headers, body or exception message (those can carry secrets); a 500 logs the exception class and request id only.
     */
    public HttpService withLog(java.util.function.Consumer<String> sink) {
        this.logger = sink;
        return this;
    }

    /**
     * Caps authorised {@code /v1} requests at {@code perMinute} on average (bursts up to that many, at most 600); the rest get
     * {@code 429} with {@code Retry-After}. 0 means no limit. Unauthorised requests are not counted, so they cannot use up the budget.
     */
    public HttpService withRateLimit(int perMinute) {
        this.limiter = perMinute <= 0 ? null : new RateLimiter(perMinute, System::nanoTime);
        return this;
    }

    HttpService withRateLimiter(RateLimiter l) {
        this.limiter = l;
        return this;
    }

    /** One audit line: who-did-what-to-which-run, never inputs, outputs, task tokens or chat ids. */
    private void audit(HttpExchange ex, String action, Map<String, Object> fields) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("action", action);
        f.put("requestId", ex.getAttribute("requestId"));
        if (ex.getAttribute("traceId") != null) {
            f.put("traceId", ex.getAttribute("traceId"));
        }
        f.putAll(fields);
        log("info", "audit", f);
    }

    /** How long {@link #close()} waits for requests in flight before interrupting them (0 to 300 seconds; default 20). */
    public HttpService withShutdownGrace(java.time.Duration d) {
        this.grace = d.isNegative() ? java.time.Duration.ZERO : d.compareTo(java.time.Duration.ofSeconds(300)) > 0 ? java.time.Duration.ofSeconds(300) : d;
        return this;
    }

    /** Stops accepting new runs and webhooks and reports not ready; requests in flight are untouched. {@link #close()} does this first. */
    void beginDrain() {
        draining = true;
    }

    private void log(String level, String msg, Map<String, Object> fields) {
        java.util.function.Consumer<String> sink = logger;
        if (sink == null) {
            return;
        }
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("ts", java.time.Instant.now().toString());
        line.put("level", level);
        line.put("msg", msg);
        line.putAll(fields);
        try {
            sink.accept(Json.write(line));
        } catch (RuntimeException e) {
            // logging must never break a request
        }
    }

    public synchronized HttpService start() throws IOException {
        server = HttpServer.create(bind, 128);
        pool = new ThreadPoolExecutor(4, 16, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(128));
        server.setExecutor(pool);
        server.createContext("/", this::handle);
        server.start();
        if (triggers != null) {
            triggers.start();
        }
        ticker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "wayang-timers");
            t.setDaemon(true);
            return t;
        });
        ticker.scheduleWithFixedDelay(() -> {
            try {
                rt.fireDueTimers();
            } catch (RuntimeException e) {
                // a failing timer must not stop the ticker, but it must not vanish either
                log("warn", "timer-failed", Map.of("error", e.getClass().getName()));
            }
        }, 1, 1, TimeUnit.SECONDS);
        return this;
    }

    public int port() {
        return server.getAddress().getPort();
    }

    @Override
    public synchronized void close() {
        beginDrain(); // /readyz now says 503, new runs and webhooks are refused, requests already in flight finish
        if (ticker != null) {
            ticker.shutdownNow();
        }
        if (triggers != null) {
            triggers.close();
        }
        long deadline = System.nanoTime() + grace.toNanos();
        try {
            while (inFlight.get() > 0 && System.nanoTime() < deadline) {
                Thread.sleep(25);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        int left = inFlight.get();
        log(left == 0 ? "info" : "warn", left == 0 ? "drained" : "drain-timeout", Map.of("inFlight", left));
        if (server != null) {
            server.stop(0);
        }
        if (pool != null) {
            pool.shutdownNow();
        }
        if (tracer != null) {
            tracer.close(); // after the last request has been recorded
        }
    }

    // ------------------------------------------------------------------ routing

    private void handle(HttpExchange ex) throws IOException {
        long t0 = System.nanoTime();
        inFlight.incrementAndGet();
        String path = ex.getRequestURI().getPath();
        String m = ex.getRequestMethod();
        String rid = ex.getRequestHeaders().getFirst("X-Request-Id");
        if (rid == null || !REQUEST_ID.matcher(rid).matches()) {
            rid = java.util.UUID.randomUUID().toString();
        }
        ex.getResponseHeaders().set("X-Request-Id", rid);
        ex.setAttribute("requestId", rid);
        String tp = ex.getRequestHeaders().getFirst("traceparent");
        java.util.regex.Matcher tm = tp == null ? null : TRACEPARENT.matcher(tp);
        if (tm != null && tm.matches() && !tm.group(1).equals("0".repeat(32))) {
            ex.setAttribute("traceId", tm.group(1)); // W3C trace context: correlate logs with the caller's trace
            ex.setAttribute("parentSampled", (Integer.parseInt(tm.group(3), 16) & 1) == 1);
            if (!tm.group(2).equals("0".repeat(16))) {
                ex.setAttribute("parentSpanId", tm.group(2));
            }
        }
        try {
            if (draining && (path.startsWith("/v1/") || path.startsWith("/hooks/") || path.equals("/approve"))) {
                ex.getResponseHeaders().set("Retry-After", "1");
                throw new Http(503, "Shutting down");
            }
            if (path.equals("/healthz")) {
                only(ex, m, "GET");
                send(ex, 200, Map.of("status", "UP"));
            } else if (path.equals("/readyz")) {
                only(ex, m, "GET");
                int missing = rt.missingSecrets().size();
                boolean ready = missing == 0 && rt.ready();
                boolean up = ready && !draining;
                send(ex, up ? 200 : 503, Map.of("ready", up, "missingSecrets", missing, "draining", draining));
            } else if (path.equals("/metrics")) {
                only(ex, m, "GET");
                if (!authorised(ex)) {
                    ex.getResponseHeaders().set("WWW-Authenticate", "Bearer");
                    throw new Http(401, "Missing or wrong API key");
                }
                int missing = rt.missingSecrets().size();
                byte[] b = metrics.render(new ServiceMetrics.Gauges(inFlight.get(), pool == null ? 0 : pool.getQueue().size(), missing == 0 && rt.ready() && !draining,
                        draining, missing, buildInfo())).getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().set("Content-Type", "text/plain; version=0.0.4; charset=utf-8");
                ex.getResponseHeaders().set("Cache-Control", "no-store");
                ex.sendResponseHeaders(200, b.length);
                try (OutputStream o = ex.getResponseBody()) {
                    o.write(b);
                }
            } else if (path.startsWith("/hooks/")) {
                hook(ex, m, path.substring(7));
            } else if (path.equals("/approve")) {
                approve(ex, m);
            } else if (path.startsWith("/v1/")) {
                if (!authorised(ex)) {
                    ex.getResponseHeaders().set("WWW-Authenticate", "Bearer");
                    throw new Http(401, "Missing or wrong API key");
                }
                if (limiter != null) {
                    long wait = limiter.tryAcquire();
                    if (wait > 0) {
                        ex.getResponseHeaders().set("Retry-After", Long.toString(wait));
                        throw new Http(429, "Rate limit exceeded");
                    }
                }
                v1(ex, m, path.substring(4).split("/", -1));
            } else {
                throw new Http(404, "Not found");
            }
        } catch (Http h) {
            send(ex, h.status, Map.of("error", h.getMessage()));
        } catch (ReleaseEngine.Unavailable u) {
            send(ex, 503, Map.of("error", u.getMessage()));
        } catch (RuntimeException e) {
            log("error", "internal-error", Map.of("requestId", rid, "error", e.getClass().getName()));
            send(ex, 500, Map.of("error", "Internal error"));
        } finally {
            int status = ex.getResponseCode();
            long took = System.nanoTime() - t0;
            ex.close();
            inFlight.decrementAndGet();
            metrics.record(ServiceMetrics.route(path), m, status, took);
            if (tracer != null && !path.equals("/healthz") && !path.equals("/readyz") && !path.equals("/metrics")) {
                long end = OtlpTraces.epochNanos(java.time.Instant.now());
                tracer.record((String) ex.getAttribute("traceId"), (String) ex.getAttribute("parentSpanId"), (Boolean) ex.getAttribute("parentSampled"),
                        ServiceMetrics.knownMethod(m) ? m : "_OTHER", spanRoute(path), status, end - took, end, rid);
            }
            if (!path.equals("/healthz") && !path.equals("/readyz") && !path.equals("/metrics")) {
                Map<String, Object> f = new LinkedHashMap<>();
                f.put("requestId", rid);
                if (ex.getAttribute("traceId") != null) {
                    f.put("traceId", ex.getAttribute("traceId"));
                }
                f.put("method", m);
                f.put("path", logPath(path));
                f.put("status", status);
                f.put("durationMs", took / 1_000_000);
                log("info", "request", f);
            }
        }
    }

    private static Map<String, String> buildInfo() {
        Map<String, String> info = new LinkedHashMap<>();
        Map<String, Object> id = identity();
        info.put("target", String.valueOf(id.getOrDefault("target", "standalone")).toLowerCase());
        info.put("wayang_version", String.valueOf(id.getOrDefault("wayangVersion", "unknown")));
        return info;
    }

    /** A signed approval link (see {@link ApprovalLinks}): the signature in the link is the authentication, not the API key. */
    private void approve(HttpExchange ex, String m) throws IOException {
        if (triggers == null) {
            throw new Http(404, "Not found");
        }
        byte[] raw = ex.getRequestBody().readNBytes(4096);
        ApprovalEndpoint.Page page = triggers.approvalPage(m, query(ex), raw);
        byte[] b = page.html().getBytes(StandardCharsets.UTF_8);
        ApprovalPages.HEADERS.forEach((k, v) -> ex.getResponseHeaders().set(k, v));
        ex.sendResponseHeaders(page.status(), b.length);
        try (OutputStream o = ex.getResponseBody()) {
            o.write(b);
        }
    }

    /** Webhooks carry their own authentication (shared secret or provider signature), not the API key. */
    private void hook(HttpExchange ex, String m, String id) throws IOException {
        if (triggers == null || !ID.matcher(id).matches()) {
            throw new Http(404, "Not found");
        }
        if (!m.equals("GET") && !m.equals("POST")) {
            ex.getResponseHeaders().set("Allow", "GET, POST");
            throw new Http(405, "Method not allowed");
        }
        byte[] raw = ex.getRequestBody().readNBytes(maxBody + 1);
        if (raw.length > maxBody) {
            throw new Http(413, "Body is larger than " + maxBody + " bytes");
        }
        Map<String, String> headers = new LinkedHashMap<>();
        ex.getRequestHeaders().forEach((k, v) -> {
            if (!v.isEmpty()) {
                headers.put(k, v.get(0));
            }
        });
        ReleaseTriggers.Reception r;
        try {
            r = triggers.receive(id, m, query(ex), headers, raw);
        } catch (ReleaseTriggers.Refused e) {
            throw new Http(e.status(), e.getMessage());
        }
        byte[] b = r.body().getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", r.json() ? "application/json; charset=utf-8" : "text/plain; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        ex.sendResponseHeaders(r.status(), b.length);
        try (OutputStream o = ex.getResponseBody()) {
            o.write(b);
        }
    }

    /**
     * What the release says about itself, for a management plane's inventory: the generator's {@code wayang/release.json} (version, target,
     * components, connectors and lock digests). Never holds secrets; absent when the engine runs outside a generated release.
     */
    static Map<String, Object> identity() {
        try (java.io.InputStream in = HttpService.class.getClassLoader().getResourceAsStream("wayang/release.json")) {
            if (in == null || !(Json.read(new String(in.readNBytes(1 << 20), StandardCharsets.UTF_8)) instanceof Map<?, ?> m)) {
                return Map.of();
            }
            Map<String, Object> out = new LinkedHashMap<>();
            for (String k : new String[] {"target", "wayangVersion", "components", "componentLockSha256", "artifacts", "artifactLockSha256", "connectors"}) {
                if (m.get(k) != null) {
                    out.put(k, m.get(k));
                }
            }
            return out;
        } catch (IOException | RuntimeException e) {
            return Map.of();
        }
    }

    private static final java.util.regex.Pattern CHAT_ID = java.util.regex.Pattern.compile("[A-Za-z0-9._:@-]{1,128}");
    private static final int MAX_MESSAGE = 16_000;

    /** The wrapping plan's agent node is called {@code agent}; its answer is {@code agent.output} (flat key) or {@code agent: {output}}. */
    static Object replyOf(Map<String, Object> vars) {
        if (vars == null) {
            return null;
        }
        if (vars.get("agent.output") != null) {
            return vars.get("agent.output");
        }
        return vars.get("agent") instanceof Map<?, ?> a ? a.get("output") : null;
    }

    private void chat(HttpExchange ex, String agent) throws IOException {
        Map<String, Object> body = body(ex);
        if (!(body.get("message") instanceof String msg) || msg.isBlank() || msg.length() > MAX_MESSAGE) {
            throw new Http(400, "\"message\" must be a non-empty string of at most " + MAX_MESSAGE + " characters");
        }
        Object c = body.get("chatId");
        if (c != null && !(c instanceof String cs && CHAT_ID.matcher(cs).matches())) {
            throw new Http(400, "\"chatId\" must be 1-128 characters of letters, digits and . _ : @ -");
        }
        String chatId = c == null ? java.util.UUID.randomUUID().toString() : (String) c;
        try {
            var run = rt.chat(agent, msg, chatId).orElseThrow(() -> new Http(404, "No such agent"));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("agent", agent);
            out.put("chatId", chatId);
            out.put("runId", run.id());
            out.put("status", run.status());
            audit(ex, "agent.chat", Map.of("agentId", agent, "runId", run.id()));
            Object reply = replyOf(run.variables());
            if (reply instanceof String) {
                out.put("reply", reply);
            }
            if (run.error() != null) {
                out.put("error", run.error());
            }
            if (wantsEventStream(ex)) {
                sendEvents(ex, out);
            } else {
                send(ex, run.error() != null ? 502 : 200, out);
            }
        } catch (ReleaseEngine.Unavailable e) {
            throw e;
        } catch (IllegalStateException e) {
            throw new Http(429, "Too many parked runs");
        }
    }

    private static boolean wantsEventStream(HttpExchange ex) {
        String a = ex.getRequestHeaders().getFirst("Accept");
        return a != null && a.toLowerCase(java.util.Locale.ROOT).contains("text/event-stream");
    }

    /**
     * The chat answer as server-sent events, for clients that ask for {@code Accept: text/event-stream}: {@code delta} ({@code {"text":...}}),
     * then {@code done} (the same JSON the plain endpoint returns), or {@code error} instead of both when the run failed. The model call is not
     * streamed token by token yet (see docs/STREAMING.md), so today the whole reply is one delta; clients written against this are unchanged
     * when real deltas arrive. Failures before the run (400, 401, 404, 429) are ordinary JSON responses.
     */
    private static void sendEvents(HttpExchange ex, Map<String, Object> out) throws IOException {
        StringBuilder sb = new StringBuilder();
        if (out.get("error") != null) {
            sb.append("event: error\ndata: ").append(Json.write(Map.of("error", String.valueOf(out.get("error"))))).append("\n\n");
        } else {
            if (out.get("reply") instanceof String text) {
                sb.append("event: delta\ndata: ").append(Json.write(Map.of("text", text))).append("\n\n");
            }
            sb.append("event: done\ndata: ").append(Json.write(out)).append("\n\n");
        }
        byte[] b = sb.toString().getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        ex.sendResponseHeaders(200, b.length);
        try (OutputStream o = ex.getResponseBody()) {
            o.write(b);
        }
    }

    private void v1(HttpExchange ex, String m, String[] p) throws IOException {
        if (p.length == 1 && p[0].equals("release")) {
            only(ex, m, "GET");
            Map<String, Object> procs = new LinkedHashMap<>();
            rt.processIds().forEach(id -> procs.put(id, rt.version(id)));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("name", rt.bundle().name());
            out.put("bundleSha256", rt.bundle().sha256());
            out.put("processes", procs);
            out.put("missingSecrets", rt.missingSecrets());
            out.put("agents", new java.util.ArrayList<>(rt.agentIds()));
            out.putAll(identity());
            send(ex, 200, out);
        } else if (p.length == 1 && p[0].equals("openapi.json")) {
            only(ex, m, "GET");
            send(ex, 200, OpenApi.build(rt.bundle().name(), rt.bundle().sha256(), rt.processIds(), rt.agentIds(), rt.connector("file-put") != null,
                    triggers != null));
        } else if (p.length >= 1 && p[0].equals("files") && p.length <= 2) {
            files(ex, m, p);
        } else if (p.length == 1 && p[0].equals("triggers")) {
            only(ex, m, "GET");
            send(ex, 200, Map.of("triggers", triggers == null ? java.util.List.of() : triggers.status()));
        } else if (p.length == 1 && p[0].equals("ratings")) {
            only(ex, m, "GET");
            send(ex, 200, triggers == null ? Map.of("up", 0, "down", 0, "triggers", Map.of()) : triggers.ratings());
        } else if (p.length == 1 && p[0].equals("agents")) {
            only(ex, m, "GET");
            send(ex, 200, Map.of("agents", new java.util.ArrayList<>(rt.agentIds())));
        } else if (p.length == 3 && p[0].equals("agents") && p[2].equals("chat")) {
            only(ex, m, "POST");
            chat(ex, id(p[1]));
        } else if (p.length == 3 && p[0].equals("processes") && p[2].equals("runs")) {
            only(ex, m, "POST");
            String id = id(p[1]);
            Map<String, Object> body = body(ex);
            Object in = body.get("input");
            if (in != null && !(in instanceof Map)) {
                throw new Http(400, "\"input\" must be an object");
            }
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> input = in == null ? Map.of() : (Map<String, Object>) in;
                var started = rt.start(id, input);
                audit(ex, "run.start", Map.of("processId", id, "runId", started.id()));
                send(ex, 201, started.toMap());
            } catch (IllegalArgumentException e) {
                throw new Http(404, "No such process");
            } catch (ReleaseEngine.Unavailable e) {
                throw e;
            } catch (IllegalStateException e) {
                throw new Http(429, "Too many parked runs");
            }
        } else if (p.length == 1 && p[0].equals("runs")) {
            only(ex, m, "GET");
            Map<String, String> q = query(ex);
            String proc = q.get("processId");
            if (proc != null) {
                id(proc);
            }
            int limit = 50;
            if (q.get("limit") != null) {
                try {
                    limit = Math.max(1, Math.min(200, Integer.parseInt(q.get("limit"))));
                } catch (NumberFormatException e) {
                    throw new Http(400, "limit must be a number");
                }
            }
            send(ex, 200, Map.of("runs", rt.list(proc, limit).stream().map(ReleaseEngine.RunInfo::toMap).toList()));
        } else if (p.length == 2 && p[0].equals("runs")) {
            only(ex, m, "GET");
            send(ex, 200, rt.get(id(p[1])).orElseThrow(() -> new Http(404, "No such run")).toMap());
        } else if (p.length == 3 && p[0].equals("runs") && p[2].equals("cancel")) {
            only(ex, m, "POST");
            if (!rt.cancel(id(p[1]))) {
                throw new Http(409, "Only a run that is waiting can be cancelled");
            }
            audit(ex, "run.cancel", Map.of("runId", p[1]));
            send(ex, 200, rt.get(p[1]).orElseThrow().toMap());
        } else if (p.length == 3 && p[0].equals("tasks") && p[2].equals("complete")) {
            only(ex, m, "POST");
            if (!TOKEN.matcher(p[1]).matches()) {
                throw new Http(400, "Bad task token");
            }
            Object out = body(ex).get("outputs");
            if (out != null && !(out instanceof Map)) {
                throw new Http(400, "\"outputs\" must be an object");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> outputs = out == null ? Map.of() : (Map<String, Object>) out;
            if (!rt.completeWait(p[1], outputs)) {
                if (rt.isRestoring(p[1])) {
                    ex.getResponseHeaders().set("Retry-After", "2");
                    throw new Http(409, "The task is being restored after a restart; try again in a moment");
                }
                throw new Http(404, "No run is waiting on that task");
            }
            audit(ex, "task.complete", Map.of());
            send(ex, 200, Map.of("completed", true));
        } else {
            throw new Http(404, "Not found");
        }
    }

    // ------------------------------------------------------------------ plumbing

    private static final int MAX_FILE = 8 << 20;

    /** Uploads and downloads go through the release's own file-* connectors, for this release's one tenant. */
    private Map<String, Object> fileCall(String connector, Map<String, Object> in) {
        tech.kayys.wayang.runtime.ServiceHandler.Connector c = rt.connector(connector);
        if (c == null) {
            throw new Http(404, "This release has no file storage");
        }
        try {
            Map<String, Object> out = c.call(Map.of(tech.kayys.wayang.runtime.SecretResolver.TENANT_VARIABLE, ReleaseEngine.TENANT), in);
            return out == null ? Map.of() : out;
        } catch (tech.kayys.wayang.runtime.ServiceHandler.ConnectorException e) {
            throw new Http(e.retryable() ? 503 : 400, e.getMessage());
        } catch (Exception e) {
            throw new Http(500, "Internal error");
        }
    }

    private void files(HttpExchange ex, String m, String[] p) throws IOException {
        if (p.length == 1) {
            if (m.equals("POST")) {
                Map<String, String> q = query(ex);
                String name = q.get("name");
                if (name == null || name.isBlank() || name.length() > 255) {
                    throw new Http(400, "Give the file name as ?name=");
                }
                byte[] raw = ex.getRequestBody().readNBytes(MAX_FILE + 1);
                if (raw.length > MAX_FILE) {
                    throw new Http(413, "File is larger than " + (MAX_FILE >> 20) + " MiB");
                }
                if (raw.length == 0) {
                    throw new Http(400, "The body is empty");
                }
                Map<String, Object> in = new LinkedHashMap<>();
                in.put("fileName", name);
                in.put("contentBase64", java.util.Base64.getEncoder().encodeToString(raw));
                if (q.get("ttlDays") != null) {
                    in.put("ttlDays", q.get("ttlDays"));
                }
                send(ex, 201, fileCall("file-put", in));
            } else if (m.equals("GET")) {
                send(ex, 200, fileCall("file-list", Map.of()));
            } else {
                ex.getResponseHeaders().set("Allow", "GET, POST");
                throw new Http(405, "Method not allowed");
            }
            return;
        }
        String id = p[1];
        if (!id.matches("[0-9a-f]{24}")) {
            throw new Http(404, "No such file");
        }
        if (m.equals("DELETE")) {
            if (!Boolean.TRUE.equals(fileCall("file-delete", Map.of("fileId", id)).get("deleted"))) {
                throw new Http(404, "No such file");
            }
            send(ex, 200, Map.of("deleted", true));
        } else if (m.equals("GET")) {
            Map<String, Object> f = fileCall("file-get", Map.of("fileId", id));
            if (!Boolean.TRUE.equals(f.get("found"))) {
                throw new Http(404, "No such file");
            }
            if (!(f.get("contentBase64") instanceof String b64)) {
                throw new Http(413, "This file is larger than " + (MAX_FILE >> 20) + " MiB and cannot be downloaded here");
            }
            byte[] bytes = java.util.Base64.getDecoder().decode(b64);
            // the name is only a label: keep it to safe characters so it cannot break the header
            String safe = String.valueOf(f.get("fileName")).replaceAll("[^A-Za-z0-9._-]", "_");
            ex.getResponseHeaders().set("Content-Type", "application/octet-stream");
            ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + safe + "\"");
            ex.getResponseHeaders().set("Cache-Control", "no-store");
            ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            ex.sendResponseHeaders(200, bytes.length);
            try (OutputStream o = ex.getResponseBody()) {
                o.write(bytes);
            }
        } else {
            ex.getResponseHeaders().set("Allow", "GET, DELETE");
            throw new Http(405, "Method not allowed");
        }
    }

    private static final class Http extends RuntimeException {
        private static final long serialVersionUID = 1L;
        final int status;

        Http(int status, String message) {
            super(message, null, false, false);
            this.status = status;
        }
    }

    private static void only(HttpExchange ex, String actual, String expected) {
        if (!actual.equals(expected)) {
            ex.getResponseHeaders().set("Allow", expected);
            throw new Http(405, "Method not allowed");
        }
    }

    private static String id(String s) {
        if (!ID.matcher(s).matches()) {
            throw new Http(400, "Bad id");
        }
        return s;
    }

    private boolean authorised(HttpExchange ex) {
        if (keyDigest == null) {
            return true;
        }
        String h = ex.getRequestHeaders().getFirst("Authorization");
        if (h == null || !h.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return false;
        }
        return MessageDigest.isEqual(keyDigest, sha256(h.substring(7).strip()));
    }

    private Map<String, Object> body(HttpExchange ex) throws IOException {
        byte[] b = ex.getRequestBody().readNBytes(maxBody + 1);
        if (b.length > maxBody) {
            throw new Http(413, "Body is larger than " + maxBody + " bytes");
        }
        if (b.length == 0) {
            return Map.of();
        }
        String ct = ex.getRequestHeaders().getFirst("Content-Type");
        if (ct == null || !ct.toLowerCase(java.util.Locale.ROOT).contains("json")) {
            throw new Http(415, "Send application/json");
        }
        Object o;
        try {
            o = Json.read(new String(b, StandardCharsets.UTF_8));
        } catch (RuntimeException e) {
            throw new Http(400, "The body is not valid JSON");
        }
        if (!(o instanceof Map<?, ?> m)) {
            throw new Http(400, "The body must be a JSON object");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> r = (Map<String, Object>) m;
        return r;
    }

    private static Map<String, String> query(HttpExchange ex) {
        Map<String, String> q = new LinkedHashMap<>();
        String raw = ex.getRequestURI().getRawQuery();
        if (raw != null) {
            for (String kv : raw.split("&")) {
                int i = kv.indexOf('=');
                if (i > 0) {
                    q.put(java.net.URLDecoder.decode(kv.substring(0, i), StandardCharsets.UTF_8),
                            java.net.URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8));
                }
            }
        }
        return q;
    }

    private static void send(HttpExchange ex, int status, Object json) throws IOException {
        byte[] b = Json.write(json).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        ex.sendResponseHeaders(status, b.length);
        try (OutputStream o = ex.getResponseBody()) {
            o.write(b);
        }
    }

    private static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Resolves the bind address from a host string; unresolvable hosts are refused rather than guessed. */
    public static InetSocketAddress address(String host, int port) {
        try {
            return new InetSocketAddress(InetAddress.getByName(host), port);
        } catch (java.net.UnknownHostException e) {
            throw new IllegalArgumentException("Cannot resolve the bind address");
        }
    }

    /**
     * The path as written to the access log. A task token (a capability to complete a task) and a webhook name are not logged:
     * {@code /v1/tasks/<token>/complete} becomes {@code /v1/tasks/{token}/complete} and {@code /hooks/<name>} becomes
     * {@code /hooks/{hook}}. Anything else is kept, cut to 200 characters.
     */
    /** The route template of a path for traces: ids and tokens never appear, so the set of values is bounded. */
    static String spanRoute(String path) {
        String[] seg = path.split("/", -1);
        if (path.startsWith("/hooks/")) {
            return "/hooks/{id}";
        }
        if (seg.length >= 3 && seg[1].equals("v1")) {
            String a = seg[2];
            boolean idd = seg.length >= 4;
            String tail = seg.length >= 5 ? "/" + seg[4] : "";
            switch (a) {
                case "runs", "files" -> {
                    return idd ? "/v1/" + a + "/{id}" + (a.equals("runs") && tail.equals("/cancel") ? tail : "") : "/v1/" + a;
                }
                case "agents" -> {
                    return idd ? "/v1/agents/{id}" + (tail.equals("/chat") ? tail : "") : "/v1/agents";
                }
                case "processes" -> {
                    return idd ? "/v1/processes/{id}" + (tail.equals("/runs") ? tail : "") : "/v1/processes";
                }
                case "tasks" -> {
                    return idd ? "/v1/tasks/{token}" + (tail.equals("/complete") ? tail : "") : "/v1/tasks";
                }
                case "release", "triggers", "ratings", "openapi.json" -> {
                    return seg.length == 3 ? "/v1/" + a : "/v1/other";
                }
                default -> {
                    return "/v1/other";
                }
            }
        }
        return "/other";
    }

    static String logPath(String path) {
        String p = path;
        if (p.startsWith("/v1/tasks/")) {
            int next = p.indexOf('/', "/v1/tasks/".length());
            p = "/v1/tasks/{token}" + (next < 0 ? "" : p.substring(next));
        } else if (p.startsWith("/hooks/")) {
            p = "/hooks/{hook}";
        }
        return p.length() > 200 ? p.substring(0, 200) : p;
    }
}
