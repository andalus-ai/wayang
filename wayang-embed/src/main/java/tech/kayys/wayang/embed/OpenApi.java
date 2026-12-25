package tech.kayys.wayang.embed;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The OpenAPI 3.0 description of one release's HTTP service, served at {@code GET /v1/openapi.json}. It is built from what the release
 * really has: the process and agent ids it contains become {@code enum}s, and the file and webhook routes appear only when the release
 * serves them. The route table is declared here, next to {@link HttpService}, and {@code OpenApiTest} fails when a documented route stops
 * existing, so the document cannot quietly drift from the service. JDK only; holds no secret, no path of the host and no value of any
 * configuration.
 */
final class OpenApi {

    private OpenApi() {
    }

    static Map<String, Object> build(String name, String bundleSha256, java.util.Collection<String> processIds, java.util.Collection<String> agentIds,
            boolean files, boolean hooks) {
        Map<String, Object> paths = new LinkedHashMap<>();

        put(paths, "/healthz", "get", op("Liveness", "Up while the process runs.", false, null, null, ok(obj("status", str()))));
        put(paths, "/readyz", "get", op("Readiness", "200 when the release can take work; 503 while a secret is missing or the service is draining.", false,
                null, null, responses(r("200", "Ready", obj("ready", bool(), "missingSecrets", integer(), "draining", bool())),
                        r("503", "Not ready", obj("ready", bool(), "missingSecrets", integer(), "draining", bool())))));
        Map<String, Object> metrics = op("Prometheus metrics", "Text exposition format. Needs the API key.", true, null, null,
                responses(rText("200", "Prometheus text format"), err("401")));
        put(paths, "/metrics", "get", metrics);

        put(paths, "/v1/openapi.json", "get", op("This document", "The OpenAPI description of this release.", true, null, null,
                responses(r("200", "OpenAPI 3.0 document", Map.of("type", "object")), err("401"))));
        put(paths, "/v1/release", "get", op("What this release is", "Name, bundle digest, process and agent ids, missing secrets and the generator's identity.", true,
                null, null, responses(r("200", "Release description", Map.of("type", "object")), err("401"))));
        put(paths, "/v1/triggers", "get", op("Triggers", "Status of the release's triggers.", true, null, null,
                responses(r("200", "Triggers", obj("triggers", array(Map.of("type", "object")))), err("401"))));
        put(paths, "/v1/ratings", "get", op("Ratings", "Thumbs counts collected by the release.", true, null, null,
                responses(r("200", "Ratings", Map.of("type", "object")), err("401"))));
        put(paths, "/v1/agents", "get", op("Agents", "Ids of the agents in this release.", true, null, null,
                responses(r("200", "Agent ids", obj("agents", array(str()))), err("401"))));

        put(paths, "/v1/agents/{id}/chat", "post", op("Chat with an agent",
                "Runs one turn. Ask for `Accept: text/event-stream` to receive the answer as server-sent events (`delta`, then `done`, or `error`).", true,
                List.of(pathParam("id", "Agent id", agentIds)), jsonBody(obj("message", str(), "chatId", str()), List.of("message")),
                responses(r("200", "The agent's answer", chatAnswer()), r("502", "The agent run failed", chatAnswer()), err("400"), err("401"), err("404"),
                        err("429"), err("503"))));

        put(paths, "/v1/processes/{id}/runs", "post", op("Start a run", "Starts the process; a run that reaches a wait is parked and can be completed through its task token.",
                true, List.of(pathParam("id", "Process id", processIds)), jsonBody(obj("input", Map.of("type", "object")), List.of()),
                responses(r("201", "The run", run()), err("400"), err("401"), err("404"), err("429"), err("503"))));
        put(paths, "/v1/runs", "get", op("List runs", "Newest first.", true,
                List.of(queryParam("processId", "Only runs of this process", str()), queryParam("limit", "1 to 200, default 50", integer())), null,
                responses(r("200", "Runs", obj("runs", array(run()))), err("400"), err("401"))));
        put(paths, "/v1/runs/{id}", "get", op("One run", null, true, List.of(pathParam("id", "Run id", null)), null,
                responses(r("200", "The run", run()), err("401"), err("404"))));
        put(paths, "/v1/runs/{id}/cancel", "post", op("Cancel a waiting run", "Only a run that is waiting can be cancelled (409 otherwise).", true,
                List.of(pathParam("id", "Run id", null)), null, responses(r("200", "The cancelled run", run()), err("401"), err("404"), err("409"))));
        put(paths, "/v1/tasks/{token}/complete", "post", op("Complete a waiting task", "The token comes from the run's `waiting` list.", true,
                List.of(pathParam("token", "Task token", null)), jsonBody(obj("outputs", Map.of("type", "object")), List.of()),
                responses(r("200", "Completed", obj("completed", bool())), err("400"), err("401"), err("404"), err("409"))));

        if (files) {
            put(paths, "/v1/files", "get", op("List files", "Files stored by this release.", true, null, null,
                    responses(r("200", "Files", Map.of("type", "object")), err("401"))));
            put(paths, "/v1/files", "post", op("Upload a file", "Raw bytes in the body, at most 8 MiB.", true,
                    List.of(queryParam("name", "File name (required, at most 255 characters)", str()), queryParam("ttlDays", "Days to keep the file", integer())),
                    Map.of("required", true, "content", Map.of("application/octet-stream", Map.of("schema", Map.of("type", "string", "format", "binary")))),
                    responses(r("201", "Stored", Map.of("type", "object")), err("400"), err("401"), err("413"), err("503"))));
            put(paths, "/v1/files/{id}", "get", op("Download a file", null, true, List.of(pathParam("id", "File id", null)), null,
                    responses(Map.of("200", Map.of("description", "The bytes", "content",
                            Map.of("application/octet-stream", Map.of("schema", Map.of("type", "string", "format", "binary"))))), err("401"), err("404"),
                            err("413"))));
            put(paths, "/v1/files/{id}", "delete", op("Delete a file", null, true, List.of(pathParam("id", "File id", null)), null,
                    responses(r("200", "Deleted", obj("deleted", bool())), err("401"), err("404"))));
        }
        if (hooks) {
            for (String m : List.of("get", "post")) {
                put(paths, "/hooks/{id}", m, op("Webhook", "Receives an external call for a trigger. Authenticated by the trigger's own signature or token, not by the API key.",
                        false, List.of(pathParam("id", "Trigger id", null)), m.equals("post") ? Map.of("content", Map.of("*/*", Map.of("schema", Map.of()))) : null,
                        responses(Map.of("default", Map.of("description", "Whatever the trigger answers"), "4XX", Map.of("description", "Refused"),
                                "413", Map.of("description", "Body too large")))));
            }
        }

        Map<String, Object> info = new LinkedHashMap<>();
        info.put("title", name == null || name.isBlank() ? "Wayang release" : name);
        info.put("version", bundleSha256 == null ? "unknown" : bundleSha256);
        info.put("description", "HTTP API of one generated Wayang release. /v1 and /metrics need `Authorization: Bearer <API key>`; /healthz and /readyz are open.");

        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("openapi", "3.0.3");
        doc.put("info", info);
        doc.put("paths", paths);
        doc.put("components", Map.of(
                "securitySchemes", Map.of("bearer", Map.of("type", "http", "scheme", "bearer")),
                "schemas", Map.of("Error", obj("error", str()))));
        return doc;
    }

    // ---------------------------------------------------------------- helpers

    @SuppressWarnings("unchecked")
    private static void put(Map<String, Object> paths, String path, String method, Map<String, Object> operation) {
        ((Map<String, Object>) paths.computeIfAbsent(path, k -> new LinkedHashMap<String, Object>())).put(method, operation);
    }

    private static Map<String, Object> op(String summary, String description, boolean secured, List<Map<String, Object>> parameters,
            Map<String, Object> requestBody, Map<String, Object> responses) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("summary", summary);
        if (description != null) {
            o.put("description", description);
        }
        if (parameters != null && !parameters.isEmpty()) {
            o.put("parameters", parameters);
        }
        if (requestBody != null) {
            o.put("requestBody", requestBody);
        }
        o.put("security", secured ? List.of(Map.of("bearer", List.of())) : List.of());
        o.put("responses", responses);
        return o;
    }

    private static Map<String, Object> pathParam(String name, String description, java.util.Collection<String> allowed) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "string");
        if (allowed != null && !allowed.isEmpty()) {
            schema.put("enum", new ArrayList<>(allowed));
        }
        return Map.of("name", name, "in", "path", "required", true, "description", description, "schema", schema);
    }

    private static Map<String, Object> queryParam(String name, String description, Map<String, Object> schema) {
        return Map.of("name", name, "in", "query", "required", false, "description", description, "schema", schema);
    }

    private static Map<String, Object> jsonBody(Map<String, Object> schema, List<String> required) {
        Map<String, Object> s = new LinkedHashMap<>(schema);
        if (!required.isEmpty()) {
            s.put("required", required);
        }
        return Map.of("required", !required.isEmpty(), "content", Map.of("application/json", Map.of("schema", s)));
    }

    @SafeVarargs
    private static Map<String, Object> responses(Map<String, Object>... one) {
        Map<String, Object> all = new LinkedHashMap<>();
        for (Map<String, Object> m : one) {
            all.putAll(m);
        }
        return all;
    }

    private static Map<String, Object> ok(Map<String, Object> schema) {
        return r("200", "OK", schema);
    }

    private static Map<String, Object> r(String code, String description, Map<String, Object> schema) {
        return Map.of(code, Map.of("description", description, "content", Map.of("application/json", Map.of("schema", schema))));
    }

    private static Map<String, Object> rText(String code, String description) {
        return Map.of(code, Map.of("description", description, "content", Map.of("text/plain", Map.of("schema", Map.of("type", "string")))));
    }

    private static Map<String, Object> err(String code) {
        String d = switch (code) {
            case "400" -> "Bad request";
            case "401" -> "Missing or wrong API key";
            case "404" -> "Not found";
            case "409" -> "Conflict";
            case "413" -> "Too large";
            case "429" -> "Rate limit exceeded or too many parked runs";
            case "503" -> "Shutting down or the engine is unavailable";
            default -> "Error";
        };
        return Map.of(code, Map.of("description", d, "content", Map.of("application/json", Map.of("schema", Map.of("$ref", "#/components/schemas/Error")))));
    }

    private static Map<String, Object> chatAnswer() {
        return obj("agent", str(), "chatId", str(), "runId", str(), "status", str(), "reply", str(), "error", str());
    }

    private static Map<String, Object> run() {
        return obj("id", str(), "processId", str(), "status", str(), "variables", Map.of("type", "object"), "executedNodes", array(str()),
                "waiting", array(Map.of("type", "object")), "error", str(), "startedAt", Map.of("type", "string", "format", "date-time"), "finishedAt",
                Map.of("type", "string", "format", "date-time"));
    }

    private static Map<String, Object> obj(Object... kv) {
        Map<String, Object> props = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            props.put((String) kv[i], kv[i + 1]);
        }
        return Map.of("type", "object", "properties", props);
    }

    private static Map<String, Object> array(Map<String, Object> items) {
        return Map.of("type", "array", "items", items);
    }

    private static Map<String, Object> str() {
        return Map.of("type", "string");
    }

    private static Map<String, Object> integer() {
        return Map.of("type", "integer");
    }

    private static Map<String, Object> bool() {
        return Map.of("type", "boolean");
    }
}
