package tech.kayys.wayang.integration.ir;
import java.util.Objects;
/** Directed transition; condition is a governed expression identifier, not executable source. */
public record RouteEdge(String fromNodeId,String toNodeId,String condition) {
 public RouteEdge { fromNodeId=req(fromNodeId,"fromNodeId"); toNodeId=req(toNodeId,"toNodeId"); if(condition!=null&&condition.isBlank()) throw new IllegalArgumentException("condition must be null or non-blank"); }
 private static String req(String v,String f) { Objects.requireNonNull(v,f); if(v.isBlank()) throw new IllegalArgumentException(f+" must not be blank"); return v; }
}
