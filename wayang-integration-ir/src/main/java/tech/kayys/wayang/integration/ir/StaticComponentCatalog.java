package tech.kayys.wayang.integration.ir;
import java.util.Objects; import java.util.Set;
/** Immutable allowlist useful for tests and small deployments. */
public record StaticComponentCatalog(Set<String> endpointComponents,Set<String> patterns) implements ComponentCatalog {
 public StaticComponentCatalog { endpointComponents=copy(endpointComponents,"endpointComponents"); patterns=copy(patterns,"patterns"); }
 public boolean supportsEndpoint(String id) { return endpointComponents.contains(id); }
 public boolean supportsPattern(String id) { return patterns.contains(id); }
 private static Set<String> copy(Set<String> v,String f) { Objects.requireNonNull(v,f); if(v.stream().anyMatch(x->x==null||x.isBlank())) throw new IllegalArgumentException(f+" contains null or blank"); return Set.copyOf(v); }
}
