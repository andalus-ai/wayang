package tech.kayys.wayang.generator.host.sandbox;

import java.util.Objects;

/** Strictly extracts PID and start-time ticks from one Linux /proc/<pid>/stat record. */
public final class LinuxProcStatParser {
    private static final int MAX_RECORD_CHARS = 16_384;
    private static final int START_TIME_INDEX_FROM_FIELD_THREE = 19;

    public record ProcessIdentity(long pid, long startTimeTicks) {
        public ProcessIdentity {
            if (pid <= 0 || startTimeTicks <= 0) {
                throw new IllegalArgumentException("Process identity values must be positive");
            }
        }
    }

    public ProcessIdentity parse(String record, long expectedPid) {
        Objects.requireNonNull(record, "record");
        // Linux procfs records are newline-terminated; accept exactly that one
        // delimiter while rejecting embedded or repeated line breaks.
        if (record.endsWith("\n")) {
            record = record.substring(0, record.length() - 1);
        }
        if (expectedPid <= 0 || record.isEmpty() || record.length() > MAX_RECORD_CHARS
                || record.indexOf('\n') >= 0 || record.indexOf('\r') >= 0
                || record.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Invalid or oversized proc stat record");
        }
        int separator = record.indexOf(' ');
        int open = record.indexOf('(');
        int close = record.lastIndexOf(')');
        if (separator <= 0 || open != separator + 1 || close <= open
                || close + 1 >= record.length() || record.charAt(close + 1) != ' ') {
            throw new IllegalArgumentException("Malformed proc stat header");
        }
        long pid = parsePositive(record.substring(0, separator), "PID");
        if (pid != expectedPid) {
            throw new IllegalArgumentException("Proc stat PID does not match the requested PID");
        }
        String command = record.substring(open + 1, close);
        if (command.isEmpty()) {
            throw new IllegalArgumentException("Proc stat command name is empty");
        }
        String tail = record.substring(close + 2).trim();
        String[] fields = tail.split("\\s+");
        if (fields.length <= START_TIME_INDEX_FROM_FIELD_THREE) {
            throw new IllegalArgumentException("Proc stat record is missing start-time field");
        }
        if (fields[0].length() != 1) {
            throw new IllegalArgumentException("Proc stat state field is malformed");
        }
        long startTime = parsePositive(fields[START_TIME_INDEX_FROM_FIELD_THREE], "start time");
        return new ProcessIdentity(pid, startTime);
    }

    private static long parsePositive(String value, String field) {
        if (value.isEmpty()) throw new IllegalArgumentException(field + " is empty");
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) < '0' || value.charAt(i) > '9') {
                throw new IllegalArgumentException(field + " must be an unsigned decimal integer");
            }
        }
        try {
            long parsed = Long.parseLong(value);
            if (parsed <= 0) throw new IllegalArgumentException(field + " must be positive");
            return parsed;
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException(field + " exceeds the supported range", failure);
        }
    }
}
