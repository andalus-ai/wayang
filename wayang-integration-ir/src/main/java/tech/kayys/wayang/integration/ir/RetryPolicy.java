package tech.kayys.wayang.integration.ir;
/** Bounded retry policy; delays are milliseconds. */
public record RetryPolicy(int maxAttempts,long initialDelayMillis,long maxDelayMillis,double multiplier,boolean useJitter) {
 public RetryPolicy { if(maxAttempts<1) throw new IllegalArgumentException("maxAttempts must be >= 1"); if(initialDelayMillis<0) throw new IllegalArgumentException("initialDelayMillis must be >= 0"); if(maxDelayMillis<initialDelayMillis) throw new IllegalArgumentException("maxDelayMillis must be >= initialDelayMillis"); if(!Double.isFinite(multiplier)||multiplier<1.0d) throw new IllegalArgumentException("multiplier must be finite and >= 1"); }
}
