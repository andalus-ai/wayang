package tech.kayys.wayang.integration.spi.agent;
import java.util.Map;
import java.util.Objects;
/** Safe authorization output passed to a provider; credentials and secret values are forbidden. */
public record AgentToolAuthorization(String connectionId,String provider,Map<String,String> attributes) {
 public AgentToolAuthorization {
  if((connectionId==null)!=(provider==null))throw new IllegalArgumentException("connectionId and provider must either both be present or both be absent");
  if(connectionId!=null){connectionId=required(connectionId,"connectionId");provider=required(provider,"provider");}
  attributes=Map.copyOf(Objects.requireNonNull(attributes,"attributes"));
  attributes.forEach((k,v)->{if(k==null||k.isBlank()||v==null)throw new IllegalArgumentException("invalid authorization attributes");});
 }
 public static AgentToolAuthorization none(){return new AgentToolAuthorization(null,null,Map.of());}
 public boolean hasAuthorizedConnection(){return connectionId!=null;}
 private static String required(String v,String f){Objects.requireNonNull(v,f);if(v.isBlank()||!v.equals(v.trim()))throw new IllegalArgumentException(f+" must be non-blank and trimmed");return v;}
}
