package tech.kayys.wayang.embed;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;

import tech.kayys.wayang.runtime.json.Json;

/**
 * Exports one server span per request of the release's HTTP service to an OpenTelemetry collector over OTLP/HTTP with the JSON encoding
 * (JDK only, no SDK). Off unless {@code OTEL_EXPORTER_OTLP_ENDPOINT} (or {@code OTEL_EXPORTER_OTLP_TRACES_ENDPOINT}) is set.
 *
 * <p>Built so that tracing can never hurt the service: spans go into a bounded queue and a request never waits for the collector; when the
 * queue is full the span is dropped and counted; a collector that is down or slow only costs a log line at most once a minute. A span holds
 * the method, the route template (never an id, query or token), the status code and the request id, plus the caller's trace id when a W3C
 * {@code traceparent} came in. Never a header value, body, path parameter or error message. The collector headers
 * ({@code OTEL_EXPORTER_OTLP_HEADERS}, often a token) are sent but never logged.
 */
final class OtlpTraces implements AutoCloseable {

    /** Sends one request; returns the HTTP status. The default is {@link java.net.http.HttpClient}; tests replace it. */
    interface Sender {
        int post(URI uri, Map<String, String> headers, byte[] body) throws IOException, InterruptedException;
    }

    record Span(String traceId, String spanId, String parentSpanId, String name, long startNanos, long endNanos, String method, String route, int status,
            String requestId) {
    }

    /**
     * Which requests are exported: the standard {@code OTEL_TRACES_SAMPLER} values {@code always_on}, {@code always_off}, {@code traceidratio} and their
     * {@code parentbased_} forms (the default is {@code parentbased_always_on}: follow the caller's sampled flag, export everything that has no caller).
     * {@code traceidratio} decides from the trace id alone, so every service that uses the same ratio keeps or drops the same traces.
     */
    static final class Sampler {
        private final boolean parentBased;
        private final double ratio; // 1 = always on, 0 = always off, in between = by trace id

        Sampler(boolean parentBased, double ratio) {
            this.parentBased = parentBased;
            this.ratio = ratio;
        }

        /** @param parentSampled the sampled flag of the caller's {@code traceparent}, or null when the request has none */
        boolean shouldSample(String traceId, Boolean parentSampled) {
            if (parentBased && parentSampled != null) {
                return parentSampled;
            }
            if (ratio >= 1.0) {
                return true;
            }
            if (ratio <= 0.0) {
                return false;
            }
            long low = Long.parseUnsignedLong(traceId.substring(16), 16) >>> 1; // the random low half of the id, 63 bits
            return low / 9.223372036854775808E18 < ratio;
        }

        static Sampler parse(String name, String arg) {
            String n = name == null ? "parentbased_always_on" : name.strip().toLowerCase(java.util.Locale.ROOT);
            boolean parent = n.startsWith("parentbased_");
            String kind = parent ? n.substring("parentbased_".length()) : n;
            switch (kind) {
                case "always_on":
                    return new Sampler(parent, 1.0);
                case "always_off":
                    return new Sampler(parent, 0.0);
                case "traceidratio":
                    double r = 1.0; // the specification's default when no argument is given
                    if (arg != null && !arg.isBlank()) {
                        try {
                            r = Double.parseDouble(arg.strip());
                        } catch (NumberFormatException e) {
                            throw new IllegalStateException("OTEL_TRACES_SAMPLER_ARG must be a number between 0 and 1");
                        }
                        if (Double.isNaN(r) || r < 0.0 || r > 1.0) {
                            throw new IllegalStateException("OTEL_TRACES_SAMPLER_ARG must be a number between 0 and 1");
                        }
                    }
                    return new Sampler(parent, r);
                default:
                    throw new IllegalStateException("OTEL_TRACES_SAMPLER must be always_on, always_off, traceidratio or parentbased_ followed by one of them");
            }
        }
    }

    static final int QUEUE = 2048;
    static final int BATCH = 128;

    private final URI endpoint;
    private final Map<String, String> headers;
    private final String service;
    private final String version;
    private final Sender sender;
    private final Consumer<String> warn;
    private final BlockingQueue<Span> queue = new ArrayBlockingQueue<>(QUEUE);
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private final AtomicLong exported = new AtomicLong();
    private final Thread worker;
    private final SecureRandom random = new SecureRandom();
    private final AtomicLong notSampled = new AtomicLong();
    private volatile Sampler sampler = new Sampler(true, 1.0); // parentbased_always_on
    private volatile boolean closed;
    private volatile long lastWarn;

    OtlpTraces(URI endpoint, Map<String, String> headers, String service, String version, Sender sender, Consumer<String> warn) {
        this.endpoint = endpoint;
        this.headers = Map.copyOf(headers);
        this.service = service;
        this.version = version;
        this.sender = sender;
        this.warn = warn == null ? s -> {
        } : warn;
        this.worker = new Thread(this::loop, "wayang-otlp");
        this.worker.setDaemon(true);
        this.worker.start();
    }

    /**
     * Reads the standard OpenTelemetry variables. Returns null when tracing is off.
     *
     * @throws IllegalStateException when a variable is set but unusable; the message names the variable, never its value
     */
    static OtlpTraces fromEnv(Function<String, String> env, String defaultService, String version, Consumer<String> warn) {
        if ("true".equalsIgnoreCase(blankToNull(env.apply("OTEL_SDK_DISABLED")))) {
            return null;
        }
        String traces = blankToNull(env.apply("OTEL_EXPORTER_OTLP_TRACES_ENDPOINT"));
        String base = blankToNull(env.apply("OTEL_EXPORTER_OTLP_ENDPOINT"));
        if (traces == null && base == null) {
            return null;
        }
        String proto = blankToNull(env.apply("OTEL_EXPORTER_OTLP_TRACES_PROTOCOL") != null ? env.apply("OTEL_EXPORTER_OTLP_TRACES_PROTOCOL")
                : env.apply("OTEL_EXPORTER_OTLP_PROTOCOL"));
        if (proto != null && !proto.equals("http/json")) {
            throw new IllegalStateException("OTEL_EXPORTER_OTLP_PROTOCOL must be http/json (this release exports OTLP over HTTP with JSON)");
        }
        URI uri = endpointUri(traces != null ? traces : base, traces == null, traces != null ? "OTEL_EXPORTER_OTLP_TRACES_ENDPOINT" : "OTEL_EXPORTER_OTLP_ENDPOINT");
        String name = blankToNull(env.apply("OTEL_SERVICE_NAME"));
        Map<String, String> headers = parseHeaders(env.apply("OTEL_EXPORTER_OTLP_TRACES_HEADERS") != null ? env.apply("OTEL_EXPORTER_OTLP_TRACES_HEADERS")
                : env.apply("OTEL_EXPORTER_OTLP_HEADERS"));
        Sampler sampler = Sampler.parse(env.apply("OTEL_TRACES_SAMPLER"), env.apply("OTEL_TRACES_SAMPLER_ARG")); // before the worker thread starts
        OtlpTraces t = new OtlpTraces(uri, headers, name != null ? name : defaultService, version, httpSender(), warn);
        t.sampler = sampler;
        return t;
    }

    static URI endpointUri(String value, boolean appendPath, String variable) {
        URI u;
        try {
            u = URI.create(value.strip());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(variable + " is not a valid URL");
        }
        String scheme = u.getScheme();
        if (!"http".equals(scheme) && !"https".equals(scheme) || u.getHost() == null) {
            throw new IllegalStateException(variable + " must be an http:// or https:// URL");
        }
        if (u.getUserInfo() != null) {
            throw new IllegalStateException(variable + " must not carry credentials in the URL; use OTEL_EXPORTER_OTLP_HEADERS");
        }
        if (!appendPath) {
            return u;
        }
        String p = u.getPath() == null ? "" : u.getPath();
        return u.resolve((p.endsWith("/") ? p : p + "/") + "v1/traces");
    }

    static Map<String, String> parseHeaders(String raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null || raw.isBlank()) {
            return out;
        }
        for (String pair : raw.split(",")) {
            int eq = pair.indexOf('=');
            String k = eq < 0 ? "" : pair.substring(0, eq).strip();
            String v = eq < 0 ? "" : pair.substring(eq + 1).strip();
            if (k.isEmpty() || !k.matches("[A-Za-z0-9!#$%&'*+.^_`|~-]+") || v.indexOf('\r') >= 0 || v.indexOf('\n') >= 0) {
                throw new IllegalStateException("OTEL_EXPORTER_OTLP_HEADERS must look like name=value,name2=value2");
            }
            if (out.size() >= 16) {
                throw new IllegalStateException("OTEL_EXPORTER_OTLP_HEADERS has more than 16 headers");
            }
            out.put(k, v);
        }
        return out;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static Sender httpSender() {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        return (uri, headers, body) -> {
            HttpRequest.Builder rb = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5)).header("Content-Type", "application/json");
            headers.forEach(rb::header);
            return client.send(rb.POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(), HttpResponse.BodyHandlers.discarding()).statusCode();
        };
    }

    // ------------------------------------------------------------------ recording

    /** Queues one finished request. Never blocks and never throws. */
    void record(String traceId, String parentSpanId, String method, String route, int status, long startNanos, long endNanos, String requestId) {
        record(traceId, parentSpanId, null, method, route, status, startNanos, endNanos, requestId);
    }

    /** @param parentSampled the sampled flag of the caller's trace context, or null when there is none */
    void record(String traceId, String parentSpanId, Boolean parentSampled, String method, String route, int status, long startNanos, long endNanos,
            String requestId) {
        if (closed) {
            return;
        }
        try {
            String tid = traceId != null ? traceId : hex(16);
            if (!sampler.shouldSample(tid, parentSampled)) {
                notSampled.incrementAndGet();
                return;
            }
            Span s = new Span(tid, hex(8), parentSpanId, method + " " + route, startNanos, endNanos, method, route, status, requestId);
            if (!queue.offer(s)) {
                dropped.incrementAndGet();
            }
        } catch (RuntimeException e) {
            dropped.incrementAndGet();
        }
    }

    /** Requests left out by the sampler (not an error; they were never meant to be exported). */
    long notSampled() {
        return notSampled.get();
    }

    private String hex(int bytes) {
        byte[] b = new byte[bytes];
        do {
            random.nextBytes(b);
        } while (allZero(b));
        StringBuilder sb = new StringBuilder(bytes * 2);
        for (byte x : b) {
            sb.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        }
        return sb.toString();
    }

    private static boolean allZero(byte[] b) {
        for (byte x : b) {
            if (x != 0) {
                return false;
            }
        }
        return true;
    }

    long dropped() {
        return dropped.get();
    }

    long failed() {
        return failed.get();
    }

    long exported() {
        return exported.get();
    }

    // ------------------------------------------------------------------ export

    private void loop() {
        while (!closed || !queue.isEmpty()) {
            try {
                Span first = queue.poll(closed ? 0 : 2, TimeUnit.SECONDS);
                if (first == null) {
                    continue;
                }
                List<Span> batch = new ArrayList<>(BATCH);
                batch.add(first);
                queue.drainTo(batch, BATCH - 1);
                send(batch);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                failed.incrementAndGet(); // the loop must survive anything
            }
        }
    }

    private void send(List<Span> batch) {
        try {
            int code = sender.post(endpoint, headers, body(batch).getBytes(StandardCharsets.UTF_8));
            if (code >= 200 && code < 300) {
                exported.addAndGet(batch.size());
            } else {
                failed.addAndGet(batch.size());
                warnOnce("the collector answered HTTP " + code);
            }
        } catch (IOException e) {
            failed.addAndGet(batch.size());
            warnOnce("the collector could not be reached (" + e.getClass().getSimpleName() + ")"); // not the message: it can hold the URL
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void warnOnce(String what) {
        long now = System.nanoTime();
        if (lastWarn == 0 || now - lastWarn > TimeUnit.MINUTES.toNanos(1)) {
            lastWarn = now == 0 ? 1 : now;
            warn.accept("trace export: " + what + "; spans are dropped, requests are unaffected");
        }
    }

    String body(List<Span> spans) {
        List<Object> out = new ArrayList<>();
        for (Span s : spans) {
            Map<String, Object> span = new LinkedHashMap<>();
            span.put("traceId", s.traceId());
            span.put("spanId", s.spanId());
            if (s.parentSpanId() != null) {
                span.put("parentSpanId", s.parentSpanId());
            }
            span.put("name", s.name());
            span.put("kind", 2); // SERVER
            span.put("startTimeUnixNano", Long.toString(s.startNanos()));
            span.put("endTimeUnixNano", Long.toString(s.endNanos()));
            List<Object> attrs = new ArrayList<>();
            attrs.add(str("http.request.method", s.method()));
            attrs.add(str("http.route", s.route()));
            attrs.add(Map.of("key", "http.response.status_code", "value", Map.of("intValue", Integer.toString(s.status()))));
            if (s.requestId() != null) {
                attrs.add(str("wayang.request_id", s.requestId()));
            }
            span.put("attributes", attrs);
            span.put("status", s.status() >= 500 ? Map.of("code", 2) : Map.of("code", 1));
            out.add(span);
        }
        List<Object> resource = new ArrayList<>();
        resource.add(str("service.name", service));
        if (version != null) {
            resource.add(str("service.version", version));
        }
        return Json.write(Map.of("resourceSpans", List.of(Map.of(
                "resource", Map.of("attributes", resource),
                "scopeSpans", List.of(Map.of("scope", Map.of("name", "wayang-release"), "spans", out))))));
    }

    private static Map<String, Object> str(String key, String value) {
        return Map.of("key", key, "value", Map.of("stringValue", value));
    }

    static long epochNanos(Instant t) {
        return t.getEpochSecond() * 1_000_000_000L + t.getNano();
    }

    /** Stops accepting spans, gives the worker a moment to send what is queued, then stops it. */
    @Override
    public void close() {
        closed = true;
        try {
            worker.join(3000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        worker.interrupt();
    }
}
