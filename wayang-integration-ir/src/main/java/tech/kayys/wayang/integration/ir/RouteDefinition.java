package tech.kayys.wayang.integration.ir;
import java.util.List; import java.util.Objects;
/** Route graph with explicit source and start node. Cycles are allowed for loop patterns. */
public record RouteDefinition(String routeId,String sourceEndpointId,String startNodeId,List<RouteNode> nodes,List<RouteEdge> edges,ErrorPolicy errorPolicy) {
 public RouteDefinition { routeId=req(routeId,"routeId"); sourceEndpointId=req(sourceEndpointId,"sourceEndpointId"); startNodeId=req(startNodeId,"startNodeId"); nodes=copy(nodes,"nodes"); edges=copy(edges,"edges"); Objects.requireNonNull(errorPolicy,"errorPolicy"); }
 private static <T> List<T> copy(List<T> v,String f) { Objects.requireNonNull(v,f); v.forEach(x->Objects.requireNonNull(x,f+" contains null")); return List.copyOf(v); }
 private static String req(String v,String f) { Objects.requireNonNull(v,f); if(v.isBlank()) throw new IllegalArgumentException(f+" must not be blank"); return v; }
}
