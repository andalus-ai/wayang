package tech.kayys.wayang.integration.ir;
import java.util.List; import java.util.Objects;
public record ValidationResult(List<ValidationIssue> errors,List<ValidationIssue> warnings) {
 public ValidationResult { errors=copy(errors,"errors"); warnings=copy(warnings,"warnings"); }
 public boolean valid() { return errors.isEmpty(); }
 private static List<ValidationIssue> copy(List<ValidationIssue> v,String f) { Objects.requireNonNull(v,f); v.forEach(x->Objects.requireNonNull(x,f+" contains null")); return List.copyOf(v); }
}
