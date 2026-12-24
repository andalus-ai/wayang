package tech.kayys.wayang.integration.ir;
import java.util.Map; import java.util.Objects;
/** Logical EIP node. patternId is not a Camel class or DSL name. */
public record RouteNode(String nodeId,String patternId,Map<String,String> properties,String targetEndpointId) {
 public RouteNode { nodeId=req(nodeId,"nodeId"); patternId=req(patternId,"patternId"); Objects.requireNonNull(properties,"properties"); properties.forEach((k,v)->{if(k==null||k.isBlank()) throw new IllegalArgumentException("property key must not be blank"); Objects.requireNonNull(v,"property value");}); properties=Map.copyOf(properties); if(targetEndpointId!=null&&targetEndpointId.isBlank()) throw new IllegalArgumentException("targetEndpointId must be null or non-blank"); }
 private static String req(String v,String f) { Objects.requireNonNull(v,f); if(v.isBlank()) throw new IllegalArgumentException(f+" must not be blank"); return v; }
}
