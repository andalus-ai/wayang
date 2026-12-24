package tech.kayys.wayang.integration.ir;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Engine-neutral, typed HTTP producer configuration.
 *
 * <p>The destination policy is resolved by the runtime. This record intentionally contains no
 * hostname, URL, credentials, arbitrary headers, or transport-specific options. It is not proof
 * that a destination is safe; the runtime must enforce the referenced egress policy at connect
 * time.</p>
 */
public record HttpEndpointConfiguration(
        String destinationPolicyId,
        HttpMethod method,
        String relativePath,
        int connectTimeoutMillis,
        int responseTimeoutMillis,
        long maxRequestBytes,
        long maxResponseBytes,
        HttpRedirectPolicy redirectPolicy) {

    private static final Pattern POLICY_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");
    private static final Pattern PATH = Pattern.compile("[A-Za-z0-9._~{}-]+(?:/[A-Za-z0-9._~{}-]+)*");
    private static final Pattern ENCODED_SEPARATOR_OR_DOT = Pattern.compile("(?i).*%(?:2e|2f|5c).*");

    public HttpEndpointConfiguration {
        Objects.requireNonNull(destinationPolicyId, "destinationPolicyId");
        if (!POLICY_ID.matcher(destinationPolicyId).matches()) {
            throw new IllegalArgumentException("destinationPolicyId has an invalid format");
        }
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(relativePath, "relativePath");
        if (relativePath.isBlank() || relativePath.length() > 2048 || relativePath.startsWith("/") || relativePath.startsWith("//")
                || relativePath.contains("\\") || relativePath.contains("?")
                || relativePath.contains("#") || relativePath.contains("@")
                || relativePath.contains(":") || relativePath.contains("\r")
                || relativePath.contains("\n") || ENCODED_SEPARATOR_OR_DOT.matcher(relativePath).matches()
                || !PATH.matcher(relativePath).matches()) {
            throw new IllegalArgumentException("relativePath must be a safe relative path template");
        }
        for (String segment : relativePath.split("/")) {
            if (segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException("relativePath must not contain traversal segments");
            }
            if ((segment.contains("{") || segment.contains("}"))
                    && !(segment.startsWith("{") && segment.endsWith("}"))) {
                throw new IllegalArgumentException("Path placeholders must use complete {name} segments");
            }
            if (segment.startsWith("{") && (segment.length() < 3
                    || !segment.substring(1, segment.length() - 1).matches("[A-Za-z][A-Za-z0-9_]{0,63}"))) {
                throw new IllegalArgumentException("Path placeholder name is invalid");
            }
        }
        if (connectTimeoutMillis < 100 || connectTimeoutMillis > 120_000) {
            throw new IllegalArgumentException("connectTimeoutMillis must be between 100 and 120000");
        }
        if (responseTimeoutMillis < 100 || responseTimeoutMillis > 300_000) {
            throw new IllegalArgumentException("responseTimeoutMillis must be between 100 and 300000");
        }
        if (maxRequestBytes < 1 || maxRequestBytes > 10_485_760L) {
            throw new IllegalArgumentException("maxRequestBytes must be between 1 and 10485760");
        }
        if (maxResponseBytes < 1 || maxResponseBytes > 10_485_760L) {
            throw new IllegalArgumentException("maxResponseBytes must be between 1 and 10485760");
        }
        Objects.requireNonNull(redirectPolicy, "redirectPolicy");
        if (redirectPolicy != HttpRedirectPolicy.DENY) {
            throw new IllegalArgumentException("Only redirectPolicy DENY is supported by this contract");
        }
    }
}
