package tech.kayys.wayang.adapter.worker.process;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import tech.kayys.wayang.runtime.ExecutionMetadata;
import tech.kayys.wayang.runtime.ExecutionRequest;

/** Builds the minimal worker request; workflow configuration and unselected variables never cross the boundary. */
final class WorkerProcessInvocationRequestFactory {
    private static final Pattern TRACEPARENT =
            Pattern.compile("^[0-9a-f]{2}-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}$");

    private final ObjectMapper mapper;

    WorkerProcessInvocationRequestFactory(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    String create(ExecutionRequest request, WorkerProcessComponentBinding binding,
            Map<String, Object> projectedInputs, boolean idempotencySupported,
            java.time.Duration timeout) throws IOException {
        ExecutionMetadata metadata = request.metadata();
        if (metadata.tenantId() == null || metadata.tenantId().isBlank()) {
            throw new IllegalArgumentException("Tenant context is required for isolated worker execution");
        }

        ObjectNode root = mapper.createObjectNode();
        root.put("protocolVersion", "1.0");
        root.put("invocationId", UUID.randomUUID().toString());
        root.put("capabilityId", binding.capabilityId());
        root.put("capabilityVersion", binding.capabilityVersion());
        root.put("implementationId", binding.implementationId());
        root.set("inputs", encodeInputs(projectedInputs));
        root.put("deadline", OffsetDateTime.now(ZoneOffset.UTC).plus(timeout).toString());
        root.put("cancellationToken", UUID.randomUUID().toString());
        if (idempotencySupported && metadata.idempotencyKey() != null
                && !metadata.idempotencyKey().isBlank()) {
            root.put("idempotencyKey", metadata.idempotencyKey());
        }

        ObjectNode context = mapper.createObjectNode();
        context.put("tenantId", metadata.tenantId());
        if (metadata.correlationId() != null && !metadata.correlationId().isBlank()) {
            context.put("correlationId", metadata.correlationId());
        }
        Map<String, String> attributes = new LinkedHashMap<>();
        metadata.attributes().forEach((key, value) -> {
            if (binding.allowedContextAttributes().contains(key) && !"traceparent".equals(key)) {
                if (value != null && value.length() <= 1024) attributes.put(key, value);
            }
        });
        String traceparent = metadata.attributes().get("traceparent");
        if (binding.allowedContextAttributes().contains("traceparent")
                && traceparent != null && TRACEPARENT.matcher(traceparent).matches()) {
            context.put("traceparent", traceparent);
        }
        if (!attributes.isEmpty()) context.set("attributes", mapper.valueToTree(attributes));
        root.set("context", context);
        if (!binding.requiredFeatures().isEmpty()) {
            root.set("requirements", mapper.valueToTree(binding.requiredFeatures()));
        }
        return mapper.writeValueAsString(root);
    }

    private ObjectNode encodeInputs(Map<String, Object> inputs) {
        ObjectNode result = mapper.createObjectNode();
        inputs.forEach((name, value) -> result.set(name, WorkerProcessValueCodec.encode(mapper, value)));
        return result;
    }
}
