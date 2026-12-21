package tech.kayys.wayang.generator.host.sandbox;

import java.math.BigInteger;
import java.util.Objects;

/**
 * Strict parsers for the scalar resource controls exposed by cgroup v2.
 *
 * <p>This class parses file contents only. It does not locate a container's
 * cgroup, establish that a file came from the host kernel, or attest that a
 * limit is applied to the inspected container. Callers must preserve that
 * provenance separately and must treat an unlimited value as insufficient
 * wherever policy requires a finite ceiling.</p>
 */
public final class CgroupV2ResourceParser {

    private static final BigInteger THOUSAND = BigInteger.valueOf(1_000);

    /**
     * A parsed resource ceiling. Unlimited values deliberately have no numeric
     * ceiling; value() is zero only as a representation invariant, not a limit.
     */
    public record Limit(boolean unlimited, long value) {
        public Limit {
            if (unlimited && value != 0 || !unlimited && value <= 0) {
                throw new IllegalArgumentException("A finite limit must be positive; an unlimited limit has no value");
            }
        }

        public static Limit unlimitedLimit() {
            return new Limit(true, 0);
        }

        public static Limit finite(long value) {
            return new Limit(false, value);
        }
    }

    /**
     * Parses cpu.max and reports the effective CPU capacity in milli-CPUs.
     * Linux format: "<quota| max> <period>". Finite capacity is rounded up
     * so the reported ceiling cannot understate the actual quota.
     */
    public Limit parseCpuMax(String content) {
        String[] fields = fields(content, 2, "cpu.max");
        long period = positiveLong(fields[1], "cpu.max period");
        if ("max".equals(fields[0])) {
            return Limit.unlimitedLimit();
        }
        long quota = positiveLong(fields[0], "cpu.max quota");
        BigInteger milliCpus = BigInteger.valueOf(quota).multiply(THOUSAND)
                .add(BigInteger.valueOf(period - 1))
                .divide(BigInteger.valueOf(period));
        if (milliCpus.signum() <= 0 || milliCpus.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0) {
            throw invalid("cpu.max capacity is outside the supported range");
        }
        return Limit.finite(milliCpus.longValueExact());
    }

    /** Parses memory.max as a positive byte ceiling or the literal unlimited value. */
    public Limit parseMemoryMax(String content) {
        return parseScalarLimit(content, "memory.max");
    }

    /** Parses pids.max as a positive process-count ceiling or the literal unlimited value. */
    public Limit parsePidsMax(String content) {
        return parseScalarLimit(content, "pids.max");
    }

    private static Limit parseScalarLimit(String content, String file) {
        String value = singleField(content, file);
        if ("max".equals(value)) {
            return Limit.unlimitedLimit();
        }
        return Limit.finite(positiveLong(value, file));
    }

    private static String[] fields(String content, int expected, String file) {
        String normalized = normalized(content, file);
        String[] fields = normalized.split(" ", -1);
        if (fields.length != expected) {
            throw invalid(file + " must contain exactly " + expected + " fields");
        }
        for (String field : fields) {
            if (field.isEmpty()) {
                throw invalid(file + " contains an empty field");
            }
        }
        return fields;
    }

    private static String singleField(String content, String file) {
        String normalized = normalized(content, file);
        if (normalized.indexOf(' ') >= 0) {
            throw invalid(file + " must contain exactly one field");
        }
        return normalized;
    }

    private static String normalized(String content, String file) {
        Objects.requireNonNull(content, file + " content");
        String value = content.endsWith("\\n")
                ? content.substring(0, content.length() - 1)
                : content;
        if (value.isEmpty() || value.indexOf('\\n') >= 0 || value.indexOf('\\r') >= 0
                || value.indexOf('\\t') >= 0 || value.startsWith(" ") || value.endsWith(" ")) {
            throw invalid(file + " is empty or contains unexpected whitespace");
        }
        return value;
    }

    private static long positiveLong(String value, String field) {
        if (!value.matches("[0-9]+")) {
            throw invalid(field + " must be an unsigned decimal integer");
        }
        try {
            long parsed = Long.parseLong(value);
            if (parsed <= 0) {
                throw invalid(field + " must be greater than zero");
            }
            return parsed;
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException(field + " exceeds the supported integer range", failure);
        }
    }

    private static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(message);
    }
}
