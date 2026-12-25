package tech.kayys.wayang.integration.ir;
/** Runtime-specific allowlist of logical endpoint components and EIP patterns. */
public interface ComponentCatalog { boolean supportsEndpoint(String componentId); boolean supportsPattern(String patternId); }
