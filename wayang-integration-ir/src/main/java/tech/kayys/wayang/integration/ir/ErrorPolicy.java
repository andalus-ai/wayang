package tech.kayys.wayang.integration.ir;
import java.util.Objects;
/** Route error behavior. DLQ target is an endpoint id, never an engine URI. */
public record ErrorPolicy(RetryPolicy retryPolicy,String deadLetterEndpointId,boolean stopOnPermanentFailure) {
 public ErrorPolicy { Objects.requireNonNull(retryPolicy,"retryPolicy"); if(deadLetterEndpointId!=null&&deadLetterEndpointId.isBlank()) throw new IllegalArgumentException("deadLetterEndpointId must be null or non-blank"); }
}
