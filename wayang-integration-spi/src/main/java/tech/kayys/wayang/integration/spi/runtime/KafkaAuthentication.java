package tech.kayys.wayang.integration.spi.runtime;

/** Closed set of supported Kafka transport/authentication modes. */
public enum KafkaAuthentication {
    TLS,
    SASL_PLAIN,
    SASL_SCRAM_SHA_256,
    SASL_SCRAM_SHA_512
}
