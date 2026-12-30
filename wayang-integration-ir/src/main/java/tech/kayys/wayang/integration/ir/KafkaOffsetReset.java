package tech.kayys.wayang.integration.ir;

/** Closed offset-reset choices; no arbitrary Kafka client configuration is exposed. */
public enum KafkaOffsetReset {
    EARLIEST,
    LATEST,
    NONE
}
