package tech.kayys.wayang.api.error;

/** Semantic class of a failure; independent of transport status. */
public enum WemErrorCategory {
    VALIDATION,
    AUTHENTICATION,
    AUTHORIZATION,
    NOT_FOUND,
    CONFLICT,
    BUSINESS,
    INTEGRATION,
    EXECUTION,
    INFRASTRUCTURE,
    INTERNAL
}
