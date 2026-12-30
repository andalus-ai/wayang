package tech.kayys.wayang.publish;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import tech.kayys.wayang.bpmn.ElementType;
import tech.kayys.wayang.bpmn.ProcessMaps;
import tech.kayys.wayang.bpmn.ProcessModel;
import tech.kayys.wayang.runtime.json.Json;

/**
 * Not a unit test: CI runs it with {@code -Dwayang.release.smoke.dir=DIR} to write real generated projects (STANDALONE and
 * SERVICE, a RAG agent, a sub-agent release) that the workflow then builds with {@code mvn package} and starts with {@code java -jar target/app.jar info}
 * (the sub-agent one with {@code serve}, see {@code .github/scripts/smoke-subagents.sh}).
 * Skipped in a normal build.
 */
@EnabledIfSystemProperty(named = "wayang.release.smoke.dir", matches = ".+")
class ReleaseSmokeGenerator {

    @Test
    void writesStandaloneAndServiceProjects() throws Exception {
        Path root = Path.of(System.getProperty("wayang.release.smoke.dir"));
        String version = System.getProperty("wayang.release.smoke.version", "0.0.1");
        for (ReleaseOptions.Target target : new ReleaseOptions.Target[] {ReleaseOptions.Target.STANDALONE, ReleaseOptions.Target.SERVICE}) {
            var o = new ReleaseOptions(target, "com.acme", "smoke-" + target.name().toLowerCase(), "1.0.0", "com.acme.smoke", version, 8080);
            var project = Publisher.generate(PublishTest.runnable(PublishTest.bundle(true, false, "Smoke")), o);
            Path dir = root.resolve(target.name().toLowerCase());
            for (Map.Entry<String, byte[]> f : project.files().entrySet()) {
                Path file = dir.resolve(f.getKey()).normalize();
                assertTrue(file.startsWith(dir), "generated path escapes the project: " + f.getKey());
                Files.createDirectories(file.getParent());
                Files.write(file, f.getValue());
            }
            assertTrue(Files.isRegularFile(dir.resolve("pom.xml")));
        }
    }

    /** A release whose agent searches a knowledge base: the generated pom must bring wayang-knowledge and the runtime must start. */
    @Test
    @SuppressWarnings("unchecked")
    void writesAnAgentReleaseWithARagTool() throws Exception {
        Path root = Path.of(System.getProperty("wayang.release.smoke.dir"));
        String version = System.getProperty("wayang.release.smoke.version", "0.0.1");
        Map<String, Object> m = (Map<String, Object>) Json.read(PublishTest.bundle(false, true, "RagAgent"));
        ((List<Object>) m.get("definitions")).add(Map.of("kind", "AGENT", "id", "helper", "publishedVersion", 1, "document", Map.of(
                "id", "helper", "name", "Helper", "model", "ollama/x", "systemPrompt", "Answer from the knowledge base.",
                "inputTemplate", "{{ question }}", "maxSteps", 3, "timeoutSeconds", 30,
                "tools", List.of(Map.of("name", "lookup", "type", "rag-search", "description", "Search contracts",
                        "config", Map.of("knowledge", "contracts"))))));
        var o = new ReleaseOptions(ReleaseOptions.Target.STANDALONE, "com.acme", "smoke-rag", "1.0.0", "com.acme.smoke", version, 8080);
        var project = Publisher.generate(PublishTest.runnable(Json.write(m)), o);
        assertTrue(new String(project.files().get("pom.xml")).contains("wayang-knowledge"));
        Path dir = root.resolve("rag");
        for (Map.Entry<String, byte[]> f : project.files().entrySet()) {
            Path file = dir.resolve(f.getKey()).normalize();
            assertTrue(file.startsWith(dir), "generated path escapes the project: " + f.getKey());
            Files.createDirectories(file.getParent());
            Files.write(file, f.getValue());
        }
    }

    /** A release whose helper agent calls a second agent (tool of type {@code agent}): CI builds its jar and runs {@code serve} against a scripted model. */
    @Test
    void writesASubAgentRelease() throws Exception {
        Path root = Path.of(System.getProperty("wayang.release.smoke.dir"));
        String version = System.getProperty("wayang.release.smoke.version", "0.0.1");
        var o = new ReleaseOptions(ReleaseOptions.Target.SERVICE, "com.acme", "smoke-subagents", "1.0.0", "com.acme.smoke", version, 8080);
        var project = Publisher.generate(PublishTest.runnable(ReleaseTemplatesTest.variantBundle("sub")), o);
        Path dir = root.resolve("subagents");
        for (Map.Entry<String, byte[]> f : project.files().entrySet()) {
            Path file = dir.resolve(f.getKey()).normalize();
            assertTrue(file.startsWith(dir), "generated path escapes the project: " + f.getKey());
            Files.createDirectories(file.getParent());
            Files.write(file, f.getValue());
        }
    }

    /**
     * A GAMELAN release whose helper agent calls a second agent: the {@code java} job (which has Gamelan installed) builds it with
     * {@code mvn package}, which compiles the generated worker sources against the real Gamelan SDK. It is not started: that needs a Gamelan server.
     */
    @Test
    void writesAGamelanRelease() throws Exception {
        Path root = Path.of(System.getProperty("wayang.release.smoke.dir"));
        String version = System.getProperty("wayang.release.smoke.version", "0.0.1");
        var o = new ReleaseOptions(ReleaseOptions.Target.GAMELAN, "com.acme", "smoke-gamelan-subagents", "1.0.0",
                "com.acme.smoke", version, 8080, ReleaseOptions.DEFAULT_GAMELAN_VERSION,
                ReleaseOptions.DEFAULT_QUARKUS_VERSION, "full", ReleaseOptions.Engine.REMOTE);
        // The generated remote worker verifies bundle integrity at startup; test fixtures use a short placeholder digest.
        String bundle = ReleaseTemplatesTest.variantBundle("sub").replace("\"deadbeef\"", "\"" + "ab".repeat(32) + "\"");
        var project = Publisher.generate(PublishTest.runnable(bundle), o);
        Path dir = root.resolve("gamelan-subagents");
        for (Map.Entry<String, byte[]> f : project.files().entrySet()) {
            Path file = dir.resolve(f.getKey()).normalize();
            assertTrue(file.startsWith(dir), "generated path escapes the project: " + f.getKey());
            Files.createDirectories(file.getParent());
            Files.write(file, f.getValue());
        }
        assertTrue(Files.isRegularFile(dir.resolve("pom.xml")));
    }

    /**
     * A GAMELAN release with one process (start, user task, end) and no agents or connectors, so it needs no model and no network: the
     * end-to-end check in {@code .github/scripts/e2e-gamelan-release.sh} starts it next to Gamelan's standalone runtime.
     */
    @Test
    void writesAPlainGamelanRelease() throws Exception {
        Path root = Path.of(System.getProperty("wayang.release.smoke.dir"));
        String version = System.getProperty("wayang.release.smoke.version", "0.0.1");
        // The e2e runs it against the Gamelan this checkout builds, and that is on Quarkus 4 (Vert.x 5): a release on the REMOTE default Quarkus (3.x,
        // Vert.x 4) fails with NoSuchMethodError on the SDK's HttpRequest.sendBuffer, so the smoke release uses the version Gamelan main uses.
        var o = new ReleaseOptions(ReleaseOptions.Target.GAMELAN, "com.acme", "smoke-gamelan-plain", "1.0.0", "com.acme.smoke", version, 8080,
                ReleaseOptions.DEFAULT_GAMELAN_VERSION, ReleaseOptions.DEFAULT_EMBEDDED_QUARKUS_VERSION, "full", ReleaseOptions.Engine.REMOTE);
        // The test bundles carry "deadbeef" as their workspace digest; a release verifies a 64-hex one at start (ReleaseIntegrity), so give it one.
        String bundle = ReleaseTemplatesTest.variantBundle("plain").replace("\"deadbeef\"", "\"" + "ab".repeat(32) + "\"");
        var project = Publisher.generate(bundle, o);
        Path dir = root.resolve("gamelan-plain");
        for (Map.Entry<String, byte[]> f : project.files().entrySet()) {
            Path file = dir.resolve(f.getKey()).normalize();
            assertTrue(file.startsWith(dir), "generated path escapes the project: " + f.getKey());
            Files.createDirectories(file.getParent());
            Files.write(file, f.getValue());
        }
        assertTrue(Files.isRegularFile(dir.resolve("pom.xml")));
    }

    /**
     * The same plain process as an EMBEDDED-engine release: the Gamelan engine runs inside the release's own JVM on Quarkus 4 and Java 25. The
     * end-to-end check in {@code .github/scripts/e2e-gamelan-embedded.sh} builds it, starts the one process, and kills and restarts it.
     */
    @Test
    @SuppressWarnings("unchecked")
    void writesAnEmbeddedEngineGamelanRelease() throws Exception {
        Path root = Path.of(System.getProperty("wayang.release.smoke.dir"));
        String version = System.getProperty("wayang.release.smoke.version", "0.0.1");
        var o = new ReleaseOptions(ReleaseOptions.Target.GAMELAN, "com.acme", "smoke-gamelan-embedded", "1.0.0", "com.acme.smoke", version, 8080,
                ReleaseOptions.DEFAULT_GAMELAN_VERSION, ReleaseOptions.DEFAULT_EMBEDDED_QUARKUS_VERSION, "full", ReleaseOptions.Engine.EMBEDDED);
        // A second process whose user task has a 20 s limit: in native wait mode that limit is the wait deadline, so the e2e script can watch it expire.
        Map<String, Object> m = (Map<String, Object>) Json.read(ReleaseTemplatesTest.variantBundle("plain"));
        ((List<Object>) m.get("definitions")).add(Map.of("kind", "PROCESS", "id", "expiring", "publishedVersion", 1, "document",
                ProcessMaps.toMap(ProcessModel.builder("expiring").name("Expiring").start("s")
                        .task("wait", ElementType.USER_TASK, Map.of("title", "Answer in time", "timeout", "PT20S"))
                        .end("e").flow("s", "wait").flow("wait", "e").build())));
        var project = Publisher.generate(PublishTest.runnable(Json.write(m)), o);
        Path dir = root.resolve("gamelan-embedded");
        for (Map.Entry<String, byte[]> f : project.files().entrySet()) {
            Path file = dir.resolve(f.getKey()).normalize();
            assertTrue(file.startsWith(dir), "generated path escapes the project: " + f.getKey());
            Files.createDirectories(file.getParent());
            Files.write(file, f.getValue());
        }
        assertTrue(Files.isRegularFile(dir.resolve("pom.xml")));
    }
}
