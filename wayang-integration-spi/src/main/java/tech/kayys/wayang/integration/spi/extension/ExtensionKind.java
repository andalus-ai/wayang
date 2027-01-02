package tech.kayys.wayang.integration.spi.extension;

/** Stable extension contribution categories understood by the engine-neutral platform. */
public enum ExtensionKind {
    CONNECTOR,
    EIP_PATTERN,
    PROCESSOR,
    EXECUTION_PROVIDER,
    TRIGGER,
    ACTION,
    AUTHENTICATION,
    STORAGE,
    AGENT_TOOL
}
