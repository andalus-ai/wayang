package tech.kayys.wayang.integration.ir;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Deterministic JSON representation for Integration IR schema versions 1, 2, 3, 4, 5, 6, 7, and 8.
 *
 * <p>This deliberately has no JSON-library dependency: field order is explicit, map keys are
 * sorted by Java String order, and list order is preserved. This is a canonicalization contract,
 * not a general-purpose JSON parser or serializer.</p>
 */
public final class CanonicalIntegrationJson {
    public static final int SUPPORTED_SCHEMA_VERSION = 8;

    private CanonicalIntegrationJson() {
    }

    public static String serialize(IntegrationDefinition definition) {
        Objects.requireNonNull(definition, "definition must not be null");
        if (definition.schemaVersion() < 1 || definition.schemaVersion() > SUPPORTED_SCHEMA_VERSION) {
            throw new IllegalArgumentException("Unsupported Integration IR schema version: "
                    + definition.schemaVersion());
        }

        StringBuilder json = new StringBuilder(512);
        json.append('{');
        field(json, "schemaVersion").append(definition.schemaVersion()).append(',');
        field(json, "integrationId");
        string(json, definition.integrationId()).append(',');
        field(json, "version");
        string(json, definition.version()).append(',');
        field(json, "endpoints").append('[');
        for (int i = 0; i < definition.endpoints().size(); i++) {
            if (i > 0) json.append(',');
            appendEndpoint(json, definition.endpoints().get(i), definition.schemaVersion());
        }
        json.append("],");
        field(json, "routes").append('[');
        for (int i = 0; i < definition.routes().size(); i++) {
            if (i > 0) json.append(',');
            appendRoute(json, definition.routes().get(i), definition.schemaVersion());
        }
        json.append(']');
        if (definition.schemaVersion() >= 3) {
            json.append(',');
            field(json, "conditionExpressions").append('[');
            for (int i = 0; i < definition.conditionExpressions().size(); i++) {
                if (i > 0) json.append(',');
                ConditionExpression expression = definition.conditionExpressions().get(i);
                json.append('{');
                field(json, "expressionId");
                string(json, expression.expressionId()).append(',');
                field(json, "kind");
                string(json, expression.kind().name()).append(',');
                field(json, "headerName");
                nullableString(json, expression.headerName()).append(',');
                if (definition.schemaVersion() >= 6) {
                    field(json, "jsonPath");
                    nullableString(json, expression.jsonPath()).append(',');
                }
                field(json, "expectedValue");
                string(json, expression.expectedValue());
                json.append('}');
            }
            json.append(']');
        }
        return json.append('}').toString();
    }

    public static String sha256(IntegrationDefinition definition) {
        return sha256(serialize(definition));
    }

    public static String sha256(String canonicalJson) {
        Objects.requireNonNull(canonicalJson, "canonicalJson must not be null");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonicalJson.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", impossible);
        }
    }

    private static void appendEndpoint(StringBuilder json, EndpointDefinition endpoint, int schemaVersion) {
        json.append('{');
        field(json, "endpointId");
        string(json, endpoint.endpointId()).append(',');
        field(json, "componentId");
        string(json, endpoint.componentId()).append(',');
        field(json, "role");
        string(json, endpoint.role().name()).append(',');
        field(json, "properties");
        appendStringMap(json, endpoint.properties());
        json.append(',');
        field(json, "secretReferences").append('{');
        boolean first = true;
        for (Map.Entry<String, SecretReference> entry : new TreeMap<>(endpoint.secretReferences()).entrySet()) {
            if (!first) json.append(',');
            first = false;
            string(json, entry.getKey()).append(':').append('{');
            field(json, "provider");
            string(json, entry.getValue().provider()).append(',');
            field(json, "key");
            string(json, entry.getValue().key()).append('}');
        }
        json.append('}');
        if (schemaVersion >= 2) {
            json.append(',');
            field(json, "httpConfiguration");
            appendHttpConfiguration(json, endpoint.httpConfiguration());
        }
        if (schemaVersion >= 4) {
            json.append(',');
            field(json, "kafkaConfiguration");
            appendKafkaConfiguration(json, endpoint.kafkaConfiguration());
        }
        if (schemaVersion >= 5) {
            json.append(',');
            field(json, "fileConfiguration");
            appendFileConfiguration(json, endpoint.fileConfiguration());
            json.append(',');
            field(json, "databaseConfiguration");
            appendDatabaseConfiguration(json, endpoint.databaseConfiguration());
            json.append(',');
            field(json, "jmsConfiguration");
            appendJmsConfiguration(json, endpoint.jmsConfiguration()).append(',');
            field(json, "amqpConfiguration");
            appendAmqpConfiguration(json, endpoint.amqpConfiguration());
        }
        json.append('}');
    }

    private static void appendKafkaConfiguration(StringBuilder json, KafkaEndpointConfiguration configuration) {
        if (configuration == null) {
            json.append("null");
            return;
        }
        json.append('{');
        field(json, "clusterPolicyId");
        string(json, configuration.clusterPolicyId()).append(',');
        field(json, "topic");
        string(json, configuration.topic()).append(',');
        field(json, "consumerGroup");
        nullableString(json, configuration.consumerGroup()).append(',');
        field(json, "offsetReset");
        if (configuration.offsetReset() == null) json.append("null");
        else string(json, configuration.offsetReset().name());
        json.append(',');
        field(json, "keyEncoding");
        string(json, configuration.keyEncoding().name()).append(',');
        field(json, "valueEncoding");
        string(json, configuration.valueEncoding().name()).append(',');
        field(json, "maxPollRecords").append(configuration.maxPollRecords()).append(',');
        field(json, "maxPollIntervalMillis").append(configuration.maxPollIntervalMillis()).append(',');
        field(json, "maxMessageBytes").append(configuration.maxMessageBytes());
        json.append('}');
    }


    private static void appendFileConfiguration(StringBuilder json, FileEndpointConfiguration c) {
        if (c == null) { json.append("null"); return; }
        json.append('{');
        field(json, "storagePolicyId"); string(json, c.storagePolicyId()).append(',');
        field(json, "relativeDirectory"); string(json, c.relativeDirectory()).append(',');
        field(json, "operation"); string(json, c.operation().name()).append(',');
        field(json, "fileNamePattern"); string(json, c.fileNamePattern()).append(',');
        field(json, "maxFileBytes").append(c.maxFileBytes()).append(',');
        field(json, "maxMessagesPerPoll").append(c.maxMessagesPerPoll()).append(',');
        field(json, "moveAfterRead").append(c.moveAfterRead());
        json.append('}');
    }

    private static void appendDatabaseConfiguration(StringBuilder json, DatabaseEndpointConfiguration c) {
        if (c == null) { json.append("null"); return; }
        json.append('{');
        field(json, "dataSourcePolicyId"); string(json, c.dataSourcePolicyId()).append(',');
        field(json, "statementId"); string(json, c.statementId()).append(',');
        field(json, "operation"); string(json, c.operation().name()).append(',');
        field(json, "fetchSize").append(c.fetchSize()).append(',');
        field(json, "maxRows").append(c.maxRows()).append(',');
        field(json, "queryTimeoutSeconds").append(c.queryTimeoutSeconds());
        json.append('}');
    }

    private static StringBuilder appendJmsConfiguration(StringBuilder json, JmsEndpointConfiguration configuration) {
        if (configuration == null) return json.append("null");
        json.append('{');
        field(json, "brokerPolicyId"); string(json, configuration.brokerPolicyId()).append(',');
        field(json, "destination"); string(json, configuration.destination()).append(',');
        field(json, "destinationType"); string(json, configuration.destinationType().name()).append(',');
        field(json, "deliveryMode"); string(json, configuration.deliveryMode().name()).append(',');
        field(json, "acknowledgementMode"); string(json, configuration.acknowledgementMode().name()).append(',');
        field(json, "durableSubscriptionName"); nullableString(json, configuration.durableSubscriptionName()).append(',');
        field(json, "transacted").append(configuration.transacted()).append(',');
        field(json, "concurrentConsumers").append(configuration.concurrentConsumers()).append(',');
        field(json, "requestReplyTimeoutMillis").append(configuration.requestReplyTimeoutMillis());
        return json.append('}');
    }

    private static StringBuilder appendAmqpConfiguration(StringBuilder json, AmqpEndpointConfiguration configuration) {
        if (configuration == null) return json.append("null");
        json.append('{');
        field(json, "brokerPolicyId"); string(json, configuration.brokerPolicyId()).append(',');
        field(json, "address"); string(json, configuration.address()).append(',');
        field(json, "deliveryMode"); string(json, configuration.deliveryMode().name()).append(',');
        field(json, "settlementMode"); string(json, configuration.settlementMode().name()).append(',');
        field(json, "durable").append(configuration.durable()).append(',');
        field(json, "prefetch").append(configuration.prefetch()).append(',');
        field(json, "requestReplyTimeoutMillis").append(configuration.requestReplyTimeoutMillis());
        return json.append('}');
    }

    private static void appendHttpConfiguration(StringBuilder json, HttpEndpointConfiguration configuration) {
        if (configuration == null) {
            json.append("null");
            return;
        }
        json.append('{');
        field(json, "destinationPolicyId");
        string(json, configuration.destinationPolicyId()).append(',');
        field(json, "method");
        string(json, configuration.method().name()).append(',');
        field(json, "relativePath");
        string(json, configuration.relativePath()).append(',');
        field(json, "connectTimeoutMillis").append(configuration.connectTimeoutMillis()).append(',');
        field(json, "responseTimeoutMillis").append(configuration.responseTimeoutMillis()).append(',');
        field(json, "maxRequestBytes").append(configuration.maxRequestBytes()).append(',');
        field(json, "maxResponseBytes").append(configuration.maxResponseBytes()).append(',');
        field(json, "redirectPolicy");
        string(json, configuration.redirectPolicy().name());
        json.append('}');
    }

    private static void appendRoute(StringBuilder json, RouteDefinition route, int schemaVersion) {
        json.append('{');
        field(json, "routeId");
        string(json, route.routeId()).append(',');
        field(json, "sourceEndpointId");
        string(json, route.sourceEndpointId()).append(',');
        field(json, "startNodeId");
        string(json, route.startNodeId()).append(',');
        field(json, "nodes").append('[');
        for (int i = 0; i < route.nodes().size(); i++) {
            if (i > 0) json.append(',');
            RouteNode node = route.nodes().get(i);
            json.append('{');
            field(json, "nodeId");
            string(json, node.nodeId()).append(',');
            field(json, "patternId");
            string(json, node.patternId()).append(',');
            field(json, "properties");
            appendStringMap(json, node.properties());
            json.append(',');
            field(json, "targetEndpointId");
            nullableString(json, node.targetEndpointId());
            json.append('}');
        }
        json.append("],");
        field(json, "edges").append('[');
        for (int i = 0; i < route.edges().size(); i++) {
            if (i > 0) json.append(',');
            RouteEdge edge = route.edges().get(i);
            json.append('{');
            field(json, "fromNodeId");
            string(json, edge.fromNodeId()).append(',');
            field(json, "toNodeId");
            string(json, edge.toNodeId()).append(',');
            field(json, "condition");
            nullableString(json, edge.condition());
            if (schemaVersion >= 3) {
                json.append(',');
                field(json, "conditionExpressionId");
                nullableString(json, edge.conditionExpressionId()).append(',');
                field(json, "defaultBranch").append(edge.defaultBranch());
            }
            json.append('}');
        }
        json.append("],");
        field(json, "errorPolicy").append('{');
        field(json, "retryPolicy").append('{');
        RetryPolicy retry = route.errorPolicy().retryPolicy();
        field(json, "maxAttempts").append(retry.maxAttempts()).append(',');
        field(json, "initialDelayMillis").append(retry.initialDelayMillis()).append(',');
        field(json, "maxDelayMillis").append(retry.maxDelayMillis()).append(',');
        field(json, "multiplier").append(Double.toString(retry.multiplier())).append(',');
        field(json, "useJitter").append(retry.useJitter()).append("},");
        field(json, "deadLetterEndpointId");
        nullableString(json, route.errorPolicy().deadLetterEndpointId()).append(',');
        field(json, "stopOnPermanentFailure").append(route.errorPolicy().stopOnPermanentFailure());
        json.append("}}");
    }

    private static void appendStringMap(StringBuilder json, Map<String, String> values) {
        json.append('{');
        boolean first = true;
        for (Map.Entry<String, String> entry : new TreeMap<>(values).entrySet()) {
            if (!first) json.append(',');
            first = false;
            string(json, entry.getKey()).append(':');
            string(json, entry.getValue());
        }
        json.append('}');
    }

    private static StringBuilder field(StringBuilder json, String name) {
        return string(json, name).append(':');
    }

    private static StringBuilder nullableString(StringBuilder json, String value) {
        return value == null ? json.append("null") : string(json, value);
    }

    private static StringBuilder string(StringBuilder json, String value) {
        json.append('"');
        for (int i = 0; i < value.length(); i++) {
            char current = value.charAt(i);
            switch (current) {
                case '"' -> json.append("\\\"");
                case '\\' -> json.append("\\\\");
                case '\b' -> json.append("\\b");
                case '\f' -> json.append("\\f");
                case '\n' -> json.append("\\n");
                case '\r' -> json.append("\\r");
                case '\t' -> json.append("\\t");
                default -> {
                    if (current < 0x20 || Character.isSurrogate(current)
                            && (i + 1 >= value.length()
                            || !Character.isSurrogatePair(current, value.charAt(i + 1)))) {
                        json.append(String.format("\\u%04x", (int) current));
                    } else {
                        json.append(current);
                        if (Character.isHighSurrogate(current)) {
                            json.append(value.charAt(++i));
                        }
                    }
                }
            }
        }
        return json.append('"');
    }
}
