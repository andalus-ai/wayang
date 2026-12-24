package tech.kayys.wayang.integration.ir;
import java.util.List; import java.util.Objects;
/** Versioned engine-neutral Integration IR. */
public record IntegrationDefinition(int schemaVersion,String integrationId,String version,List<EndpointDefinition> endpoints,List<RouteDefinition> routes) {
 public IntegrationDefinition { if(schemaVersion<1) throw new IllegalArgumentException("schemaVersion must be positive"); integrationId=req(integrationId,"integrationId"); version=req(version,"version"); endpoints=copy(endpoints,"endpoints"); routes=copy(routes,"routes"); }
 private static <T> List<T> copy(List<T> v,String f) { Objects.requireNonNull(v,f); v.forEach(x->Objects.requireNonNull(x,f+" contains null")); return List.copyOf(v); }
 private static String req(String v,String f) { Objects.requireNonNull(v,f); if(v.isBlank()) throw new IllegalArgumentException(f+" must not be blank"); return v; }
}
