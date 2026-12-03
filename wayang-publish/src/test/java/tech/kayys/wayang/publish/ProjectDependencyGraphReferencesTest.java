package tech.kayys.wayang.publish;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.bpmn.ElementType;
import tech.kayys.wayang.bpmn.ProcessMaps;
import tech.kayys.wayang.bpmn.ProcessModel;
import tech.kayys.wayang.runtime.json.Json;

/** Definition-to-definition attribution in the generated project dependency graph. */
class ProjectDependencyGraphReferencesTest {

    private static final ReleaseOptions OPTS = new ReleaseOptions(ReleaseOptions.Target.SERVICE, "com.acme",
            "reference-release", "1.0.0", "com.acme.release", "0.0.1", 8080);

    @SuppressWarnings("unchecked")
    private static Map<String, Object> bundle(boolean includeSkill) {
        Map<String, Object> root = (Map<String, Object>) Json.read(PublishTest.bundle(false, true, "References"));
        List<Object> definitions = (List<Object>) root.get("definitions");
        definitions.removeIf(d -> d instanceof Map<?, ?> x && "AGENT".equals(x.get("kind"))); // this test defines its own helper

        Map<String, Object> agent = new LinkedHashMap<>();
        agent.put("id", "helper");
        agent.put("name", "Helper");
        agent.put("model", "ollama/test-model");
        agent.put("systemPrompt", "Help the user.");
        agent.put("skills", List.of("triage"));
        agent.put("tools", List.of(Map.of("name", "lookup", "type", "http",
                "description", "Look up a record", "config", Map.of("token", "${secret:LOOKUP_TOKEN}")),
                Map.of("name", "draw", "type", "image-generate", "config", Map.of("model", "m", "apiKey", "${secret:LOOKUP_TOKEN}"))));
        definitions.add(Map.of("kind", "AGENT", "id", "helper", "publishedVersion", 2, "document", agent));

        if (includeSkill) {
            Map<String, Object> skill = Map.of("id", "triage", "name", "Triage",
                    "instructions", "Classify the incoming request.",
                    "tools", List.of(Map.of("name", "ping", "type", "http"), Map.of("name", "draw", "type", "image-generate")));
            definitions.add(Map.of("kind", "SKILL", "id", "triage", "publishedVersion", 3, "document", skill));
        }
        ProcessModel automation = ProcessModel.builder("automation").name("Automation").start("start")
                .task("decide", ElementType.BUSINESS_RULE_TASK, Map.of("model", "loan-decision"))
                .task("route", ElementType.EIP_TASK, Map.of("pipeline", Map.of("delivery", "AT_LEAST_ONCE", "steps", List.of(
                        Map.of("type", "choice", "branches", List.of(Map.of("when", "body.ok",
                                "steps", List.of(Map.of("type", "call", "connector", "http",
                                        "config", Map.of("url", "${config:API_URL}"))))))))))
                .task("ingest", ElementType.SERVICE_TASK, Map.of("connector", "rag-ingest", "knowledge", "contracts",
                        "embedder", Map.of("type", "hashing")))
                .task("store", ElementType.SERVICE_TASK, Map.of("connector", "file-put"))
                .end("end").flow("start", "decide").flow("decide", "route").flow("route", "ingest")
                .flow("ingest", "store").flow("store", "end").build();
        definitions.add(Map.of("kind", "PROCESS", "id", "automation", "publishedVersion", 1,
                "document", ProcessMaps.toMap(automation)));
        Map<String, Object> decision = Map.of("id", "loan-decision", "decisions",
                List.of(Map.of("name", "approved", "type", "literal", "expression", "true")));
        definitions.add(Map.of("kind", "DECISION", "id", "loan-decision", "publishedVersion", 1, "document", decision));
        return root;
    }

    private static Map<?, ?> graph(Map<String, Object> bundle) {
        var project = Publisher.generate(Json.write(bundle), OPTS);
        byte[] bytes = project.files().get("src/main/resources/wayang/project-dependency-graph.json");
        assertNotNull(bytes);
        return (Map<?, ?>) Json.read(new String(bytes, StandardCharsets.UTF_8));
    }

    @Test
    void graphAttributesProcessAgentSkillAndToolConnectorReferences() {
        Map<?, ?> graph = graph(bundle(true));

        List<?> references = (List<?>) graph.get("references");
        assertTrue(references.stream().anyMatch(value -> {
            Map<?, ?> ref = (Map<?, ?>) value;
            return "ask-1".equals(ref.get("from")) && "PROCESS_AGENT".equals(ref.get("type"))
                    && "helper".equals(ref.get("to")) && "AGENT".equals(ref.get("toKind"));
        }), references.toString());
        assertTrue(references.stream().anyMatch(value -> {
            Map<?, ?> ref = (Map<?, ?>) value;
            return "helper".equals(ref.get("from")) && "AGENT_SKILL".equals(ref.get("type"))
                    && "triage".equals(ref.get("to")) && "SKILL".equals(ref.get("toKind"));
        }), references.toString());

        List<?> external = (List<?>) graph.get("externalReferences");
        assertTrue(external.stream().anyMatch(value -> {
            Map<?, ?> ref = (Map<?, ?>) value;
            return "helper".equals(ref.get("from")) && "AGENT_TOOL".equals(ref.get("type"))
                    && "http".equals(ref.get("to")) && "CONNECTOR_TYPE".equals(ref.get("toKind"))
                    && "lookup".equals(ref.get("binding"));
        }), external.toString());
        assertTrue(((List<?>) graph.get("unresolvedReferences")).isEmpty());

        List<?> components = (List<?>) graph.get("components");
        String imageComponent = components.stream().map(value -> (Map<?, ?>) value)
                .filter(component -> "CONNECTOR".equals(component.get("kind"))
                        && String.valueOf(component.get("id")).endsWith(".image-generate"))
                .map(component -> String.valueOf(component.get("id"))).findFirst().orElseThrow();
        List<?> definitions = (List<?>) graph.get("definitions");
        Map<?, ?> helper = definitions.stream().map(value -> (Map<?, ?>) value)
                .filter(value -> "AGENT".equals(value.get("kind")) && "helper".equals(value.get("id")))
                .findFirst().orElseThrow();
        Map<?, ?> skill = definitions.stream().map(value -> (Map<?, ?>) value)
                .filter(value -> "SKILL".equals(value.get("kind")) && "triage".equals(value.get("id")))
                .findFirst().orElseThrow();
        assertTrue(((List<?>) helper.get("componentRoots")).contains(imageComponent));
        assertTrue(((List<?>) skill.get("componentRoots")).contains(imageComponent));

        String serialized = Json.write(graph);
        assertFalse(serialized.contains("LOOKUP_TOKEN"));
        assertFalse(serialized.contains("${secret:"));
    }

    @Test
    void graphAttributesDecisionEipRagAndFileStorageDependencies() {
        Map<?, ?> graph = graph(bundle(true));
        List<?> references = (List<?>) graph.get("references");
        assertTrue(references.stream().anyMatch(value -> {
            Map<?, ?> ref = (Map<?, ?>) value;
            return "automation".equals(ref.get("from")) && "PROCESS_DECISION".equals(ref.get("type"))
                    && "loan-decision".equals(ref.get("to")) && "DECISION".equals(ref.get("toKind"));
        }), references.toString());

        List<?> external = (List<?>) graph.get("externalReferences");
        assertTrue(external.stream().anyMatch(value -> {
            Map<?, ?> ref = (Map<?, ?>) value;
            return "automation".equals(ref.get("from")) && "EIP_PIPELINE_CALL".equals(ref.get("type"))
                    && "http".equals(ref.get("to"));
        }), external.toString());
        assertTrue(external.stream().anyMatch(value -> {
            Map<?, ?> ref = (Map<?, ?>) value;
            return "automation".equals(ref.get("from")) && "RAG_KNOWLEDGE".equals(ref.get("type"))
                    && "contracts".equals(ref.get("to")) && "KNOWLEDGE_BASE".equals(ref.get("toKind"));
        }), external.toString());
        assertTrue(external.stream().anyMatch(value -> {
            Map<?, ?> ref = (Map<?, ?>) value;
            return "automation".equals(ref.get("from")) && "RAG_EMBEDDER".equals(ref.get("type"))
                    && "hashing".equals(ref.get("to")) && "EMBEDDER_TYPE".equals(ref.get("toKind"));
        }), external.toString());
        assertTrue(external.stream().anyMatch(value -> {
            Map<?, ?> ref = (Map<?, ?>) value;
            return "automation".equals(ref.get("from")) && "FILE_STORAGE".equals(ref.get("type"))
                    && "filesystem".equals(ref.get("to")) && "STORAGE_BACKEND".equals(ref.get("toKind"));
        }), external.toString());
    }

    @Test
    void publishRejectsMissingRequiredAgentReference() {
        Map<String, Object> input = bundle(true);
        @SuppressWarnings("unchecked")
        List<Object> definitions = (List<Object>) input.get("definitions");
        definitions.removeIf(value -> value instanceof Map<?, ?> definition && "AGENT".equals(definition.get("kind")));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> Publisher.generate(Json.write(input), OPTS));
        assertTrue(error.getMessage().contains("unresolved required definition references"), error.getMessage());
        assertTrue(error.getMessage().contains("PROCESS_AGENT"), error.getMessage());
        assertTrue(error.getMessage().contains("ask-1"), error.getMessage());
        assertTrue(error.getMessage().contains("helper"), error.getMessage());
    }

    @Test
    void publishRejectsMissingRequiredDecisionReference() {
        Map<String, Object> input = bundle(true);
        @SuppressWarnings("unchecked")
        List<Object> definitions = (List<Object>) input.get("definitions");
        definitions.removeIf(value -> value instanceof Map<?, ?> definition && "DECISION".equals(definition.get("kind")));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> Publisher.generate(Json.write(input), OPTS));
        assertTrue(error.getMessage().contains("unresolved required definition references"), error.getMessage());
        assertTrue(error.getMessage().contains("PROCESS_DECISION"), error.getMessage());
        assertTrue(error.getMessage().contains("loan-decision"), error.getMessage());
    }
}
