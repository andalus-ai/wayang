package tech.kayys.wayang.integration.ir;
import java.util.Map; import java.util.Objects;
/** Engine-neutral endpoint declaration; componentId is resolved through an approved catalog. */
public record EndpointDefinition(String endpointId,String componentId,EndpointRole role,Map<String,String> properties,Map<String,SecretReference> secretReferences) {
 public EndpointDefinition { endpointId=req(endpointId,"endpointId"); componentId=req(componentId,"componentId"); Objects.requireNonNull(role,"role"); properties=copy(properties,"properties"); secretReferences=copy(secretReferences,"secretReferences"); }
 private static <T> Map<String,T> copy(Map<String,T> m,String f) { Objects.requireNonNull(m,f); m.forEach((k,v)->{if(k==null||k.isBlank()) throw new IllegalArgumentException(f+" keys must not be blank"); Objects.requireNonNull(v,f+" values must not be null");}); return Map.copyOf(m); }
 private static String req(String v,String f) { Objects.requireNonNull(v,f); if(v.isBlank()) throw new IllegalArgumentException(f+" must not be blank"); return v; }
}
