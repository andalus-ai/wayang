package tech.kayys.wayang.integration.ir;
import java.util.Objects;
public record ValidationIssue(String code,String path,String message) {
 public ValidationIssue { code=req(code,"code"); path=req(path,"path"); message=req(message,"message"); }
 private static String req(String v,String f) { Objects.requireNonNull(v,f); if(v.isBlank()) throw new IllegalArgumentException(f+" must not be blank"); return v; }
}
