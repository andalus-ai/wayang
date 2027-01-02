package tech.kayys.wayang.integration.camel;

import java.util.Set;

/**
 * Trusted classpath extension that compiles a complete route containing one or more
 * custom Wayang EIP pattern IDs into the Camel adapter's immutable execution plan.
 *
 * <p>Implementations are executable application code, not workspace-installed plugins.
 * They must validate every node/property they own, enforce bounded resource use, resolve
 * all endpoints through the supplied context, and never accept Camel DSL or endpoint URIs
 * from Integration IR. A provider must not claim built-in pattern IDs.</p>
 */
public interface CamelEipPatternCompiler {
    /** Stable lowercase provider identifier. */
    String compilerId();

    /** Provider implementation version, recorded in deployment provenance. */
    String version();

    /** Custom logical pattern IDs owned by this compiler. */
    Set<String> patternIds();

    /**
     * Compile the complete route. The returned plan is consumed by the installed Camel
     * runtime; it must use only reviewed execution-plan fields and bounded options.
     */
    CamelRouteCompiler.CompiledRoute compile(CamelEipPatternCompilationContext context);
}
