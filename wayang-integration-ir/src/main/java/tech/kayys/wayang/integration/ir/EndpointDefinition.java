package tech.kayys.wayang.integration.ir;

import java.util.Map;
import java.util.Objects;

/** Engine-neutral endpoint declaration; componentId is resolved through an approved catalog. */
public record EndpointDefinition(
        String endpointId,
        String componentId,
        EndpointRole role,
        Map<String, String> properties,
        Map<String, SecretReference> secretReferences,
        HttpEndpointConfiguration httpConfiguration,
        KafkaEndpointConfiguration kafkaConfiguration,
        FileEndpointConfiguration fileConfiguration,
        DatabaseEndpointConfiguration databaseConfiguration,
        JmsEndpointConfiguration jmsConfiguration,
        AmqpEndpointConfiguration amqpConfiguration) {

    /** Backwards-compatible constructor for schema-v1 endpoint definitions. */
    public EndpointDefinition(String endpointId, String componentId, EndpointRole role,
            Map<String, String> properties, Map<String, SecretReference> secretReferences) {
        this(endpointId, componentId, role, properties, secretReferences,
                null, null, null, null, null, null);
    }

    /** Backwards-compatible constructor for schema-v2/v3 endpoint definitions. */
    public EndpointDefinition(String endpointId, String componentId, EndpointRole role,
            Map<String, String> properties, Map<String, SecretReference> secretReferences,
            HttpEndpointConfiguration httpConfiguration) {
        this(endpointId, componentId, role, properties, secretReferences,
                httpConfiguration, null, null, null, null, null);
    }

    /** Backwards-compatible constructor for schema-v4 endpoint definitions. */
    public EndpointDefinition(String endpointId, String componentId, EndpointRole role,
            Map<String, String> properties, Map<String, SecretReference> secretReferences,
            HttpEndpointConfiguration httpConfiguration, KafkaEndpointConfiguration kafkaConfiguration) {
        this(endpointId, componentId, role, properties, secretReferences,
                httpConfiguration, kafkaConfiguration, null, null, null, null);
    }

    /** Backwards-compatible constructor for schema-v5 file/database endpoint definitions. */
    public EndpointDefinition(String endpointId, String componentId, EndpointRole role,
            Map<String, String> properties, Map<String, SecretReference> secretReferences,
            HttpEndpointConfiguration httpConfiguration, KafkaEndpointConfiguration kafkaConfiguration,
            FileEndpointConfiguration fileConfiguration, DatabaseEndpointConfiguration databaseConfiguration) {
        this(endpointId, componentId, role, properties, secretReferences,
                httpConfiguration, kafkaConfiguration, fileConfiguration, databaseConfiguration, null, null);
    }

    /** Backwards-compatible constructor for schema-v5 JMS/AMQP endpoint definitions. */
    public EndpointDefinition(String endpointId, String componentId, EndpointRole role,
            Map<String, String> properties, Map<String, SecretReference> secretReferences,
            HttpEndpointConfiguration httpConfiguration, KafkaEndpointConfiguration kafkaConfiguration,
            JmsEndpointConfiguration jmsConfiguration, AmqpEndpointConfiguration amqpConfiguration) {
        this(endpointId, componentId, role, properties, secretReferences,
                httpConfiguration, kafkaConfiguration, null, null, jmsConfiguration, amqpConfiguration);
    }

    public EndpointDefinition {
        endpointId = required(endpointId, "endpointId");
        componentId = required(componentId, "componentId");
        Objects.requireNonNull(role, "role");
        properties = copy(properties, "properties");
        secretReferences = copy(secretReferences, "secretReferences");
    }

    private static <T> Map<String, T> copy(Map<String, T> values, String field) {
        Objects.requireNonNull(values, field);
        values.forEach((key, value) -> {
            if (key == null || key.isBlank()) {
                throw new IllegalArgumentException(field + " keys must not be blank");
            }
            Objects.requireNonNull(value, field + " values must not be null");
        });
        return Map.copyOf(values);
    }

    private static String required(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value;
    }
}
