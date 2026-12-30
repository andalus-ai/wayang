package tech.kayys.wayang.adapter.worker.process;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Protocol child used by adapter tests; never launches external services. */
public final class WorkerProcessAdapterChild {
    private WorkerProcessAdapterChild() {
    }

    public static void main(String[] args) throws Exception {
        String mode = args.length == 0 ? "success" : args[0];
        ObjectMapper mapper = new ObjectMapper();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            String hello = reader.readLine();
            if (hello == null || !hello.contains("\"HELLO\"")) return;
            System.out.println("""
                    {"type":"READY","description":{"protocolVersions":["1.0"],"workerId":"adapter-worker","capabilities":[{"capabilityId":"math.solve","versions":["1.0.0"],"implementationId":"impl.adapter","inputSchemaRef":"https://example.test/input.json","outputSchemaRef":"https://example.test/output.json","idempotent":%s,"cancellationSupported":false}],"features":[],"limits":{"maxRequestBytes":8192,"maxResponseBytes":8192,"maxConcurrency":1}}}
                    """.formatted(!"non-idempotent-failure".equals(mode)).strip());
            System.out.flush();
            if ("exit-after-ready".equals(mode)) { Thread.sleep(250); return; }

            String invoke = reader.readLine();
            if (invoke == null) return;
            JsonNode firstFrame = mapper.readTree(invoke);
            if ("DRAIN".equals(firstFrame.path("type").asText())) {
                if ("no-drain-ack".equals(mode)) return;
                System.out.println("{\"type\":\"DRAINED\"}");
                System.out.flush();
                return;
            }
            if (!"INVOKE".equals(firstFrame.path("type").asText())) return;
            if ("unknown".equals(mode) || "slow".equals(mode)) {
                // Keep the invocation active while the host initiates shutdown.
                // The child intentionally does not read the queued DRAIN frame
                // until this work finishes, exercising the bounded drain/kill path.
                Thread.sleep(10_000);
                return;
            }

            JsonNode frame = mapper.readTree(invoke);
            JsonNode request = frame.path("request");
            JsonNode inputs = request.path("inputs");
            boolean onlyAllowedInput = inputs.size() == 1 && inputs.has("safe");
            boolean noConfiguration = !request.has("configuration");
            boolean tenantPresent = "tenant-a".equals(request.path("context").path("tenantId").asText());
            boolean traceparentPresent = request.path("context").has("traceparent");
            boolean privateAttributeAbsent = !request.path("context").path("attributes").has("private");

            String invocationId = request.path("invocationId").asText();
            String response;
            if (mode.endsWith("failure")) {
                response = """
                        {"protocolVersion":"1.0","invocationId":"%s","status":"FAILED","error":{"code":"IMPLEMENTATION_FAILED","message":"deliberate test failure","retryable":true}}
                        """.formatted(invocationId).strip();
            } else {
                response = """
                        {"protocolVersion":"1.0","invocationId":"%s","status":"SUCCEEDED","outputs":{"answer":{"type":"string","schemaVersion":"1.0","value":"ok"},"nullable":{"type":"null","schemaVersion":"1.0","value":null},"onlyAllowedInput":{"type":"boolean","schemaVersion":"1.0","value":%s},"noConfiguration":{"type":"boolean","schemaVersion":"1.0","value":%s},"tenantPresent":{"type":"boolean","schemaVersion":"1.0","value":%s},"traceparentPresent":{"type":"boolean","schemaVersion":"1.0","value":%s},"privateAttributeAbsent":{"type":"boolean","schemaVersion":"1.0","value":%s}}}
                        """.formatted(invocationId, onlyAllowedInput, noConfiguration, tenantPresent, traceparentPresent, privateAttributeAbsent).strip();
            }
            System.out.println("{\"type\":\"RESULT\",\"response\":" + response + "}");
            System.out.flush();
            String control;
            while ((control = reader.readLine()) != null) {
                JsonNode controlFrame = mapper.readTree(control);
                if ("DRAIN".equals(controlFrame.path("type").asText())) {
                    if ("no-drain-ack".equals(mode)) return;
                    System.out.println("{\"type\":\"DRAINED\"}");
                    System.out.flush();
                    return;
                }
            }
        }
    }
}
