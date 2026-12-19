package tech.kayys.wayang.generator.host.protocol;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Applies redaction and aggregate limits before untrusted worker diagnostics reach a sink.
 *
 * <p>This is a second line of defence after the sandbox adapter's raw stderr byte ceiling.
 * It does not replace that adapter-level limit: bytes must be bounded before decoding too.</p>
 */
public final class DiagnosticStreamGuard {
    private static final Pattern BEARER = Pattern.compile(
            "(?i)\\b(authorization\\s*[:=]\\s*bearer\\s+|bearer\\s+)[A-Za-z0-9._~+/=-]+");
    private static final Pattern SECRET_ASSIGNMENT = Pattern.compile(
            "(?i)\\b(password|passwd|token|secret|api[_-]?key|access[_-]?key|client[_-]?secret)\\s*([=:]\\s*)(?:\"[^\"]*\"|'[^']*'|[^\\s,;]+)");
    private static final Pattern URL_CREDENTIALS = Pattern.compile(
            "(?i)(https?://)[^/\\s:@]+:[^/\\s@]+@");
    private static final Pattern AWS_ACCESS_KEY = Pattern.compile("\\bAKIA[0-9A-Z]{16}\\b");

    public record Limits(int maxDiagnostics, long maxTotalUtf8Bytes, int maxMessageUtf8Bytes) {
        public Limits {
            if (maxDiagnostics <= 0 || maxTotalUtf8Bytes <= 0 || maxMessageUtf8Bytes <= 0) {
                throw new IllegalArgumentException("Diagnostic limits must be positive");
            }
        }
    }

    private final Limits limits;
    private long acceptedUtf8Bytes;
    private int acceptedCount;
    private long droppedCount;

    public DiagnosticStreamGuard(Limits limits) {
        this.limits = Objects.requireNonNull(limits, "limits");
    }

    /**
     * Redacts and forwards one decoded diagnostic. Returns false when it is dropped by
     * the configured count/byte budget. The sink is invoked only with bounded safe text.
     */
    public synchronized boolean accept(WorkerPayloadCodec.Diagnostic diagnostic,
                                       Consumer<WorkerPayloadCodec.Diagnostic> sink) {
        Objects.requireNonNull(diagnostic, "diagnostic");
        Objects.requireNonNull(sink, "sink");
        if (acceptedCount >= limits.maxDiagnostics()
                || acceptedUtf8Bytes >= limits.maxTotalUtf8Bytes()) {
            droppedCount++;
            return false;
        }

        String redacted = redact(diagnostic.message());
        long remaining = limits.maxTotalUtf8Bytes() - acceptedUtf8Bytes;
        int messageBudget = (int) Math.min(limits.maxMessageUtf8Bytes(), remaining);
        String bounded = truncateUtf8(redacted, messageBudget);
        long bytes = utf8Length(diagnostic.code()) + utf8Length(bounded);
        if (bounded.isEmpty() || bytes > remaining) {
            droppedCount++;
            return false;
        }

        WorkerPayloadCodec.Diagnostic safe =
                new WorkerPayloadCodec.Diagnostic(diagnostic.code(), bounded);
        sink.accept(safe);
        acceptedCount++;
        acceptedUtf8Bytes += bytes;
        return true;
    }

    public synchronized int acceptedCount() {
        return acceptedCount;
    }

    public synchronized long acceptedUtf8Bytes() {
        return acceptedUtf8Bytes;
    }

    public synchronized long droppedCount() {
        return droppedCount;
    }

    private static String redact(String message) {
        String value = BEARER.matcher(message).replaceAll("$1[REDACTED]");
        value = SECRET_ASSIGNMENT.matcher(value).replaceAll("$1$2[REDACTED]");
        value = URL_CREDENTIALS.matcher(value).replaceAll("$1[REDACTED]@");
        return AWS_ACCESS_KEY.matcher(value).replaceAll("[REDACTED]");
    }

    private static String truncateUtf8(String value, int maxBytes) {
        if (maxBytes <= 0) return "";
        if (utf8Length(value) <= maxBytes) return value;
        int end = 0;
        int used = 0;
        while (end < value.length()) {
            int codePoint = value.codePointAt(end);
            int chars = Character.charCount(codePoint);
            int bytes = utf8Length(new String(Character.toChars(codePoint)));
            if (used > maxBytes - bytes) break;
            used += bytes;
            end += chars;
        }
        return value.substring(0, end);
    }

    private static int utf8Length(String value) {
        return value.getBytes(StandardCharsets.UTF_8).length;
    }
}
