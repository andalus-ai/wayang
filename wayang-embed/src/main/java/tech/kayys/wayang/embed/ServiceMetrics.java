package tech.kayys.wayang.embed;

import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Prometheus text-format metrics of the release's HTTP service, JDK only. Labels are bounded by construction (a fixed route set, known
 * methods, status classes), so a client cannot grow the series count; no path, id, header or body ever becomes a label.
 */
final class ServiceMetrics {

    static final double[] BUCKETS = {0.01, 0.05, 0.1, 0.5, 1, 5, 30, 120};
    private static final Set<String> V1 = Set.of("release", "files", "triggers", "ratings", "agents", "processes", "runs", "tasks", "openapi.json");
    private static final Set<String> METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS");

    private final long startNanos = System.nanoTime();
    private final Map<String, LongAdder> requests = new ConcurrentHashMap<>();
    private final Map<String, LongAdder[]> buckets = new ConcurrentHashMap<>(); // route -> one adder per bucket, plus +Inf
    private final Map<String, LongAdder> nanos = new ConcurrentHashMap<>();

    static boolean knownMethod(String m) {
        return METHODS.contains(m);
    }

    /** The bounded route label for a request path. */
    static String route(String path) {
        if (path.equals("/healthz") || path.equals("/readyz") || path.equals("/metrics")) {
            return path.substring(1);
        }
        if (path.startsWith("/hooks/")) {
            return "hooks";
        }
        if (path.equals("/approve")) {
            return "approve";
        }
        if (path.startsWith("/v1/")) {
            String seg = path.substring(4);
            int slash = seg.indexOf('/');
            seg = slash < 0 ? seg : seg.substring(0, slash);
            return V1.contains(seg) ? "v1_" + seg.replace(".json", "") : "v1_other";
        }
        return "other";
    }

    void record(String route, String method, int status, long durationNanos) {
        String m = METHODS.contains(method) ? method : "OTHER";
        requests.computeIfAbsent(route + '\u0000' + m + '\u0000' + (status / 100) + "xx", k -> new LongAdder()).increment();
        LongAdder[] b = buckets.computeIfAbsent(route, k -> newBuckets());
        double s = durationNanos / 1e9;
        for (int i = 0; i < BUCKETS.length; i++) {
            if (s <= BUCKETS[i]) {
                b[i].increment();
            }
        }
        b[BUCKETS.length].increment(); // +Inf, the count
        nanos.computeIfAbsent(route, k -> new LongAdder()).add(durationNanos);
    }

    private static LongAdder[] newBuckets() {
        LongAdder[] a = new LongAdder[BUCKETS.length + 1];
        for (int i = 0; i < a.length; i++) {
            a[i] = new LongAdder();
        }
        return a;
    }

    /** Gauges supplied by the service at scrape time. */
    record Gauges(int inFlight, int queued, boolean ready, boolean draining, int missingSecrets, Map<String, String> info) {
    }

    String render(Gauges g) {
        StringBuilder sb = new StringBuilder(4096);
        sb.append("# HELP wayang_http_requests_total HTTP requests by route, method and status class.\n# TYPE wayang_http_requests_total counter\n");
        for (Map.Entry<String, LongAdder> e : new TreeMap<>(requests).entrySet()) {
            String[] k = e.getKey().split("\u0000");
            sb.append("wayang_http_requests_total{route=\"").append(k[0]).append("\",method=\"").append(k[1]).append("\",code=\"").append(k[2])
                    .append("\"} ").append(e.getValue().sum()).append('\n');
        }
        sb.append("# HELP wayang_http_request_duration_seconds HTTP request duration by route.\n# TYPE wayang_http_request_duration_seconds histogram\n");
        for (Map.Entry<String, LongAdder[]> e : new TreeMap<>(buckets).entrySet()) {
            String r = e.getKey();
            LongAdder[] b = e.getValue();
            for (int i = 0; i < BUCKETS.length; i++) {
                sb.append("wayang_http_request_duration_seconds_bucket{route=\"").append(r).append("\",le=\"").append(BUCKETS[i]).append("\"} ").append(b[i].sum()).append('\n');
            }
            long count = b[BUCKETS.length].sum();
            sb.append("wayang_http_request_duration_seconds_bucket{route=\"").append(r).append("\",le=\"+Inf\"} ").append(count).append('\n');
            sb.append("wayang_http_request_duration_seconds_sum{route=\"").append(r).append("\"} ").append(nanos.getOrDefault(r, new LongAdder()).sum() / 1e9).append('\n');
            sb.append("wayang_http_request_duration_seconds_count{route=\"").append(r).append("\"} ").append(count).append('\n');
        }
        gauge(sb, "wayang_http_in_flight_requests", "Requests being handled now.", g.inFlight());
        gauge(sb, "wayang_http_queue_size", "Requests waiting for a worker thread.", g.queued());
        gauge(sb, "wayang_ready", "1 when /readyz answers 200.", g.ready() ? 1 : 0);
        gauge(sb, "wayang_draining", "1 while the service is shutting down and refusing new work.", g.draining() ? 1 : 0);
        gauge(sb, "wayang_missing_secrets", "Required secrets that are not set (a count, never names).", g.missingSecrets());
        gauge(sb, "wayang_uptime_seconds", "Seconds since the service started.", (System.nanoTime() - startNanos) / 1_000_000_000L);
        var mem = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        gauge(sb, "jvm_memory_heap_used_bytes", "Heap in use.", mem.getUsed());
        gauge(sb, "jvm_threads_live", "Live JVM threads.", ManagementFactory.getThreadMXBean().getThreadCount());
        sb.append("# HELP wayang_build_info The release, as labels.\n# TYPE wayang_build_info gauge\nwayang_build_info{");
        boolean first = true;
        for (Map.Entry<String, String> e : new TreeMap<>(g.info()).entrySet()) {
            sb.append(first ? "" : ",").append(e.getKey()).append("=\"").append(escape(e.getValue())).append('"');
            first = false;
        }
        sb.append("} 1\n");
        return sb.toString();
    }

    private static void gauge(StringBuilder sb, String name, String help, long v) {
        sb.append("# HELP ").append(name).append(' ').append(help).append("\n# TYPE ").append(name).append(" gauge\n").append(name).append(' ').append(v).append('\n');
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }

    static List<String> routes() {
        return List.of("healthz", "readyz", "metrics", "hooks", "v1_runs", "v1_other", "other");
    }
}
