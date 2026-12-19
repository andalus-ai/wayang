package tech.kayys.wayang.api.error;

/** Operational impact of an error, not a measure of HTTP status. */
public enum WemErrorSeverity {
    INFO,
    WARNING,
    ERROR,
    CRITICAL
}
