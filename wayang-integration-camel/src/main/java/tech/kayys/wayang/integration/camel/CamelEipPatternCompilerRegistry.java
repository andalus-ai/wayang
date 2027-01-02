package tech.kayys.wayang.integration.camel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.regex.Pattern;

/** Immutable registry for trusted executable EIP pattern compilers. */
public final class CamelEipPatternCompilerRegistry {
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z][a-z0-9.-]{0,127}");
    private static final Set<String> BUILT_IN_PATTERN_IDS = Set.of(
            "wayang.send", "wayang.content-based-router", "wayang.transform",
            "wayang.json-transform", "wayang.filter", "wayang.multicast",
            "wayang.recipient-list", "wayang.routing-slip", "wayang.dynamic-router");

    private final Map<String, CamelEipPatternCompiler> byPatternId;
    private final Map<String, String> versionsByPatternId;
    private final Map<String, CamelEipPatternCompiler> byCompilerId;

    public CamelEipPatternCompilerRegistry(Collection<? extends CamelEipPatternCompiler> compilers) {
        Objects.requireNonNull(compilers, "compilers");
        Map<String, CamelEipPatternCompiler> providers = new LinkedHashMap<>();
        Map<String, CamelEipPatternCompiler> patterns = new LinkedHashMap<>();
        Map<String, String> versions = new LinkedHashMap<>();
        for (CamelEipPatternCompiler compiler : compilers) {
            Objects.requireNonNull(compiler, "compiler");
            String id = requireIdentifier(compiler.compilerId(), "compilerId");
            String version = Objects.requireNonNull(compiler.version(), "compiler.version").trim();
            if (version.isEmpty()) throw new IllegalArgumentException("EIP compiler version must not be blank: " + id);
            if (providers.putIfAbsent(id, compiler) != null) {
                throw new IllegalArgumentException("Duplicate EIP compiler identifier: " + id);
            }
            Set<String> declared = Objects.requireNonNull(compiler.patternIds(), id + ".patternIds");
            if (declared.isEmpty()) throw new IllegalArgumentException("EIP compiler must declare pattern IDs: " + id);
            for (String patternId : declared) {
                String pattern = requireIdentifier(patternId, "patternId");
                if (BUILT_IN_PATTERN_IDS.contains(pattern)) {
                    throw new IllegalArgumentException("Third-party EIP compilers cannot override built-in pattern: " + pattern);
                }
                if (patterns.putIfAbsent(pattern, compiler) != null) {
                    throw new IllegalArgumentException("Duplicate executable EIP pattern registration: " + pattern);
                }
                versions.put(pattern, version);
            }
        }
        this.byCompilerId = Map.copyOf(providers);
        this.byPatternId = Map.copyOf(patterns);
        this.versionsByPatternId = Map.copyOf(versions);
    }

    public static CamelEipPatternCompilerRegistry empty() {
        return new CamelEipPatternCompilerRegistry(List.of());
    }

    /** Discover providers only from a trusted application class loader. */
    public static CamelEipPatternCompilerRegistry discover(ClassLoader classLoader) {
        Objects.requireNonNull(classLoader, "classLoader");
        List<CamelEipPatternCompiler> compilers = new ArrayList<>();
        ServiceLoader.load(CamelEipPatternCompiler.class, classLoader).forEach(compilers::add);
        return new CamelEipPatternCompilerRegistry(compilers);
    }

    public CamelEipPatternCompiler compilerFor(String patternId) {
        return byPatternId.get(patternId);
    }

    public boolean supports(String patternId) {
        return byPatternId.containsKey(patternId);
    }

    public Set<String> patternIds() {
        return byPatternId.keySet();
    }

    /** Pattern-to-provider version mapping for deployment manifests and SBOM provenance. */
    public Map<String, String> versionsByPatternId() {
        return versionsByPatternId;
    }

    public Map<String, CamelEipPatternCompiler> compilers() {
        return byCompilerId;
    }

    private static String requireIdentifier(String value, String field) {
        if (value == null || !IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException(field + " must be a lowercase logical identifier");
        }
        return value;
    }
}
