package tech.kayys.wayang.integration.camel;

import java.util.Set;

/**
 * Declarative contribution to the Camel adapter's reviewed capability allowlist.
 *
 * <p>Extensions describe logical Wayang identifiers only. They do not register arbitrary
 * Camel URIs, Java classes, processors, expressions, or executable code. Executable endpoint
 * and pattern providers are introduced through narrower SPIs in subsequent milestones.</p>
 */
public interface CamelRuntimeExtension {
    String extensionId();

    String version();

    Set<String> endpointComponents();

    Set<String> eipPatterns();
}
