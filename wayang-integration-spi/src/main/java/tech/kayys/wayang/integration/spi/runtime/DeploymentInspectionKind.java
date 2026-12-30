package tech.kayys.wayang.integration.spi.runtime;

/** Describes whether a runtime can authoritatively inspect a deployment identifier. */
public enum DeploymentInspectionKind {
    /** The runtime recognizes this deployment and supplies its observed lifecycle status. */
    PRESENT,
    /** The runtime supports inspection but does not recognize this deployment identifier. */
    NOT_FOUND,
    /** The runtime does not implement deployment inspection. */
    UNSUPPORTED
}
