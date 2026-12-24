package tech.kayys.wayang.integration.ir;
import java.util.Objects;
/** Reference to secret material; never contains the secret itself. */
public record SecretReference(String provider,String key) {
 public SecretReference { provider=required(provider,"provider"); key=required(key,"key"); }
 private static String required(String v,String f) { Objects.requireNonNull(v,f+" must not be null"); if(v.isBlank()) throw new IllegalArgumentException(f+" must not be blank"); return v; }
}
