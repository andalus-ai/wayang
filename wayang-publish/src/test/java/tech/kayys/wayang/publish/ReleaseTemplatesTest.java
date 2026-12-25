package tech.kayys.wayang.publish;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.json.Json;

/**
 * The release files that come from templates. The golden files under {@code src/test/resources/golden/release} are what the Java generators
 * produced before the move to templates, byte for byte: a change in them is a change in every release generated from now on.
 */
class ReleaseTemplatesTest {

    static final String[] MIGRATED = {"Dockerfile", ".dockerignore", ".gitignore", ".env.example", "deploy/kubernetes.yaml", "README.md",
            "src/main/resources/application.properties", "pom.xml",
            "src/main/java/com/acme/gold/App.java", "src/main/java/com/acme/gold/Agents.java", "src/main/java/com/acme/gold/ReleaseApp.java",
            "src/main/java/com/acme/gold/ReleaseWiring.java", "src/main/java/com/acme/gold/WebClientProvider.java",
            "src/main/java/com/acme/gold/LegacyJacksonProducer.java",
            "src/main/java/com/acme/gold/Wiring.java", "src/main/java/com/acme/gold/Processes.java"};

    private static Map<String, Object> hooks(String base) {
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) Json.read(base);
        List<Map<String, Object>> triggers = List.of(
                trigger("gh", "WEBHOOK", Map.of("auth", "github", "secret", "${secret:GH_SECRET}", "allowedRepos", List.of("acme/app"))),
                trigger("feed", "POLL", Map.of("source", "rss", "url", "https://example.com/feed.xml")),
                trigger("plain", "WEBHOOK", Map.of()));
        m.put("triggers", triggers);
        m.put("config", Map.of("project", new LinkedHashMap<>(Map.of("API_URL", "http://example.invalid/", "NOTE", "two\nlines & <b>"))));
        m.put("requires", Map.of("secrets", List.of("GH_SECRET"), "externalSecrets", List.of(), "oauthConnections", List.of(), "config", List.of("API_URL", "NOTE")));
        return m;
    }

    private static Map<String, Object> trigger(String id, String kind, Map<String, Object> config) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("id", id);
        t.put("kind", kind);
        t.put("processId", "report");
        t.put("enabled", true);
        t.put("config", config);
        return t;
    }

    /** The helper agent calls a second one, so the release carries the sub-agent note and two agents. */
    @SuppressWarnings("unchecked")
    private static String subAgents() {
        Map<String, Object> m = (Map<String, Object>) Json.read(PublishTest.bundle(false, true, "Sub"));
        List<Object> defs = (List<Object>) m.get("definitions");
        defs.removeIf(d -> d instanceof Map<?, ?> x && "AGENT".equals(x.get("kind")));
        Map<String, Object> ask = Map.of("name", "ask-specialist", "type", "agent", "description", "Ask the specialist", "config", Map.of("agent", "specialist"));
        defs.add(Map.of("kind", "AGENT", "id", "helper", "publishedVersion", 1, "document", Map.of("id", "helper", "name", "helper", "model", "ollama/x", "tools", List.of(ask))));
        defs.add(Map.of("kind", "AGENT", "id", "specialist", "publishedVersion", 1, "document", Map.of("id", "specialist", "name", "specialist", "model", "ollama/x")));
        return Json.write(m);
    }

    /** An agent released on its own: no process in the bundle. */
    @SuppressWarnings("unchecked")
    private static String agentOnly() {
        Map<String, Object> m = (Map<String, Object>) Json.read(PublishTest.bundle(false, true, "Solo"));
        ((List<Object>) m.get("definitions")).removeIf(d -> d instanceof Map<?, ?> x && "PROCESS".equals(x.get("kind")));
        return Json.write(m);
    }

    /** Targets a variant can be released for: an agent-only release is refused on Gamelan (it needs a process). */
    static boolean releasable(ReleaseOptions.Target target, String variant) {
        return !(variant.equals("agentonly") && target == ReleaseOptions.Target.GAMELAN);
    }

    static String variantBundle(String variant) {
        return switch (variant) {
            case "sub" -> subAgents();
            case "agentonly" -> agentOnly();
            case "plain" -> PublishTest.bundle(false, false, "Gold false");
            case "rich" -> PublishTest.bundle(true, true, "Gold true");
            case "hooks" -> Json.write(hooks(PublishTest.bundle(false, false, "Hooks")));
            default -> throw new IllegalArgumentException(variant);
        };
    }

    static ReleaseOptions options(ReleaseOptions.Target target, String variant) {
        return variant.equals("hooks")
                ? new ReleaseOptions(target, "com.acme", "gold-release", "1.2.3", "com.acme.gold", "0.0.1", 9090)
                : new ReleaseOptions(target, "com.acme", "gold-release", "1.2.3", "com.acme.gold", "0.0.1", 9090,
                        ReleaseOptions.DEFAULT_GAMELAN_VERSION, ReleaseOptions.DEFAULT_QUARKUS_VERSION, "full");
    }

    private static String golden(String dir, String file) throws IOException {
        try (var in = ReleaseTemplatesTest.class.getResourceAsStream("/golden/release/" + dir + "/" + file + ".golden")) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    static final List<String> EMBEDDED_FILES = List.of("pom.xml", "Dockerfile", "deploy/kubernetes.yaml", "README.md", ".env.example",
            "src/main/resources/application.properties", "src/main/java/com/acme/gold/ReleaseApp.java");

    static ReleaseOptions embeddedOptions() {
        return new ReleaseOptions(ReleaseOptions.Target.GAMELAN, "com.acme", "gold-release", "1.2.3", "com.acme.gold", "0.0.1", 9090,
                ReleaseOptions.DEFAULT_GAMELAN_VERSION, ReleaseOptions.DEFAULT_EMBEDDED_QUARKUS_VERSION, "full", ReleaseOptions.Engine.EMBEDDED);
    }

    @Test
    void anEmbeddedEngineReleaseMatchesItsGoldenFilesAndRunsGamelanInProcess() throws IOException {
        var project = Publisher.generate(variantBundle("plain"), embeddedOptions());
        for (String file : EMBEDDED_FILES) {
            String expected = golden("GAMELAN-embedded", file);
            assertNotNull(expected, "missing golden for " + file);
            assertNotNull(project.files().get(file), "lacks " + file);
            assertEquals(expected, new String(project.files().get(file), StandardCharsets.UTF_8), "GAMELAN-embedded/" + file);
        }
        String pom = new String(project.files().get("pom.xml"), StandardCharsets.UTF_8);
        assertTrue(pom.contains("gamelan-sdk-executor-local") && pom.contains("gamelan-sdk-client-local") && pom.contains("<artifactId>gamelan-engine</artifactId>"));
        assertFalse(pom.contains("gamelan-sdk-executor-remote") || pom.contains("gamelan-sdk-client-remote"), "no remote SDK in an embedded release");
        assertTrue(pom.contains("<maven.compiler.release>25</maven.compiler.release>") && pom.contains("<quarkus.platform.version>4.0.1<"));
        assertFalse(project.files().containsKey("src/main/java/com/acme/gold/WebClientProvider.java"), "the engine brings its own web client");
        String props = new String(project.files().get("src/main/resources/application.properties"), StandardCharsets.UTF_8);
        assertTrue(props.contains("gamelan.executor.transport=LOCAL") && props.contains("quarkus.http.host=127.0.0.1")
                && props.contains("gamelan.workflow.persistence.store=file") && !props.contains("engine.grpc"), props);
        String app = new String(project.files().get("src/main/java/com/acme/gold/ReleaseApp.java"), StandardCharsets.UTF_8);
        assertTrue(app.contains("GamelanClients.local(runManager, definitions") && !app.contains("WAYANG_GAMELAN_ENDPOINT"), app);
        assertTrue(new String(project.files().get("src/main/resources/wayang/release.json"), StandardCharsets.UTF_8).contains("\"engine\":\"EMBEDDED\""));
    }

    @Test
    void theEngineOptionIsValidatedAndAGamelanReleaseDefaultsToEmbedded() {
        var dflt = ReleaseOptions.of(Map.of("target", "GAMELAN"), "my-release", "0.0.1");
        assertEquals(ReleaseOptions.Engine.EMBEDDED, dflt.engine(), "the standalone edition is the default for a GAMELAN release");
        assertEquals(ReleaseOptions.DEFAULT_EMBEDDED_QUARKUS_VERSION, dflt.quarkusVersion());
        var remote = ReleaseOptions.of(Map.of("target", "GAMELAN", "engine", "remote"), "my-release", "0.0.1");
        assertEquals(ReleaseOptions.Engine.REMOTE, remote.engine(), "a Gamelan server you run is the explicit choice");
        assertEquals(ReleaseOptions.DEFAULT_QUARKUS_VERSION, remote.quarkusVersion());
        assertEquals(ReleaseOptions.Engine.REMOTE, ReleaseOptions.of(Map.of("target", "SERVICE"), "my-release", "0.0.1").engine());
        assertEquals(ReleaseOptions.Engine.REMOTE, ReleaseOptions.of(Map.of(), "my-release", "0.0.1").engine());
        var embedded = ReleaseOptions.of(Map.of("target", "GAMELAN", "engine", "embedded"), "my-release", "0.0.1");
        assertEquals(ReleaseOptions.Engine.EMBEDDED, embedded.engine());
        assertEquals(ReleaseOptions.DEFAULT_EMBEDDED_QUARKUS_VERSION, embedded.quarkusVersion(), "Gamelan's runtime is built on Quarkus 4");
        assertThrows(IllegalArgumentException.class, () -> ReleaseOptions.of(Map.of("target", "SERVICE", "engine", "EMBEDDED"), "r", "0.0.1"));
        assertThrows(IllegalArgumentException.class, () -> ReleaseOptions.of(Map.of("target", "GAMELAN", "engine", "CLUSTER"), "r", "0.0.1"));
        assertThrows(IllegalArgumentException.class, () -> ReleaseOptions.of(Map.of("target", "GAMELAN", "engine", "EMBEDDED", "quarkusVersion", "3.32.2"), "r", "0.0.1"));
        assertEquals(ReleaseOptions.Engine.REMOTE, new ReleaseOptions(ReleaseOptions.Target.SERVICE, "com.acme", "r", "1", "com.acme.r", "0.0.1", 8080).engine());
    }

    @Test
    void everyTemplatedFileIsByteForByteWhatTheJavaGeneratorsProduced() throws IOException {
        int compared = 0;
        for (ReleaseOptions.Target target : ReleaseOptions.Target.values()) {
            for (String variant : List.of("plain", "rich", "hooks", "sub", "agentonly")) {
                if (!releasable(target, variant)) {
                    continue;
                }
                var project = Publisher.generate(variantBundle(variant), options(target, variant));
                String dir = target + "-" + variant;
                for (String file : MIGRATED) {
                    String expected = golden(dir, file);
                    byte[] actual = project.files().get(file);
                    if (expected == null) {
                        assertNull(actual, dir + " should not have " + file);
                    } else {
                        assertNotNull(actual, dir + " lacks " + file);
                        assertEquals(expected, new String(actual, StandardCharsets.UTF_8), dir + "/" + file);
                        compared++;
                    }
                }
            }
        }
        assertEquals(159, compared, "every templated file of every variant that can be released for a target (14 releases)");
    }

    @Test
    void theManifestIsSoundAndEveryTemplateIsUsed() throws IOException, URISyntaxException {
        List<ReleaseTemplates.Entry> entries = ReleaseTemplates.manifest();
        assertFalse(entries.isEmpty());
        Set<String> listed = new HashSet<>();
        Map<String, Object> model = ReleaseModel.of(options(ReleaseOptions.Target.SERVICE, "plain"),
                tech.kayys.wayang.embed.ReleaseBundle.parse(PublishTest.bundle(false, false, "x")), List.of(),
                new ReleaseModel.Facts(List.of("p"), List.of(), List.of(), List.of(), false, List.of(), List.of()));
        for (var e : entries) {
            listed.add(e.template()); // two targets may share one template
            assertDoesNotThrow(() -> ReleaseTemplates.resource(e.template()), e.template());
            for (String c : e.conditions()) {
                String flag = c.startsWith("!") ? c.substring(1) : c;
                assertTrue(model.get(flag) instanceof Boolean, "the model has no flag " + flag);
            }
        }
        Path root = Path.of(ReleaseTemplates.class.getResource("/tech/kayys/wayang/publish/templates/files.manifest").toURI()).getParent();
        try (Stream<Path> files = Files.walk(root)) {
            Set<String> onDisk = new HashSet<>();
            files.filter(Files::isRegularFile).forEach(p -> onDisk.add(root.relativize(p).toString().replace('\\', '/')));
            onDisk.remove("files.manifest");
            assertEquals(onDisk, listed, "a template that no manifest line uses (or a line without a template)");
        }
    }

    @Test
    void aManifestLineCannotTargetWhatJavaStillGenerates() {
        // The lock files, the bundle and the dependency-verification script are produced by code that checks them; a template line for one of
        // them would be refused when the project is assembled, and is caught here first.
        for (var e : ReleaseTemplates.manifest()) {
            assertFalse(e.output().contains("wayang/") || e.output().startsWith("scripts/"), e.output());
        }
    }

    @Test
    void processConstantsAreNamedAndNumberedByJavaAndPrintedEscapedByTheTemplate() throws Exception {
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) Json.read(PublishTest.bundle(false, false, "Names"));
        @SuppressWarnings("unchecked")
        List<Object> defs = (List<Object>) m.get("definitions");
        @SuppressWarnings("unchecked")
        Map<String, Object> first = (Map<String, Object>) defs.get(0);
        for (String id : List.of("a-b", "a_b", "9x")) {
            Map<String, Object> d = new LinkedHashMap<>(first);
            d.put("id", id);
            defs.add(d);
        }
        var consts = Publisher.processConstants(tech.kayys.wayang.embed.ReleaseBundle.parse(Json.write(m)));
        assertEquals(List.of("REPORT", "A_B", "A_B_2", "P_9X"), consts.stream().map(c -> c.get("const")).toList());

        // a hostile id cannot end a string literal: the template is rendered with the java escaper
        Map<String, Object> model = new LinkedHashMap<>(ReleaseModel.of(options(ReleaseOptions.Target.SERVICE, "plain"),
                tech.kayys.wayang.embed.ReleaseBundle.parse(PublishTest.bundle(false, false, "x")), List.of(),
                new ReleaseModel.Facts(List.of("p"), List.of(), List.of(), List.of(), false, List.of(), List.of())));
        model.put("processConsts", List.of(Map.of("const", "X", "id", "a\"b\\c\n", "version", 3)));
        var entry = ReleaseTemplates.manifest().stream().filter(e -> e.output().endsWith("/Processes.java")).findFirst().orElseThrow();
        assertEquals("java", entry.escape());
        String text = TemplateEngine.render(entry.template(), ReleaseTemplates.resource(entry.template()), model, Publisher::java);
        assertTrue(text.contains("public static final String X = \"a\\\"b\\\\c\\n\";"), text);
        assertTrue(text.contains("v.put(X, 3);"), text);
    }

    private static final List<String> EVERY_OPTIONAL = List.of("wayang-connectors", "wayang-multimodal", "wayang-mcp", "wayang-knowledge", "wayang-rag-pdf",
            "wayang-endpoints", "wayang-endpoints-kafka", "wayang-endpoints-sftp", "wayang-endpoints-ftp", "wayang-endpoints-amqp", "wayang-endpoints-jms");

    @Test
    void aPomWithEveryOptionalDependencyIsWhatTheJavaGeneratorProduced() throws IOException {
        for (ReleaseOptions.Target target : List.of(ReleaseOptions.Target.SERVICE, ReleaseOptions.Target.GAMELAN)) {
            var model = ReleaseModel.of(options(target, "plain"), tech.kayys.wayang.embed.ReleaseBundle.parse(PublishTest.bundle(false, false, "All <deps> & more")),
                    List.of(), new ReleaseModel.Facts(List.of("p"), List.of(), List.of(), List.of(), false, List.of(), EVERY_OPTIONAL));
            String pom = ReleaseTemplates.render(model).get("pom.xml");
            assertEquals(golden(target + "-alldeps", "pom.xml"), pom, target.toString());
            assertTrue(pom.contains("<name>All deps  more</name>"), "the project name is cleaned before it is printed");
        }
    }

    @Test
    void thePomEscapesXmlEvenIfAValueSlippedPastTheOptionChecks() {
        var model = new LinkedHashMap<>(ReleaseModel.of(options(ReleaseOptions.Target.SERVICE, "plain"),
                tech.kayys.wayang.embed.ReleaseBundle.parse(PublishTest.bundle(false, false, "x")), List.of(),
                new ReleaseModel.Facts(List.of("p"), List.of(), List.of(), List.of(), false, List.of(), List.of())));
        model.put("groupId", "a</groupId><evil/>&");
        String pom = ReleaseTemplates.render(model).get("pom.xml");
        assertTrue(pom.contains("<groupId>a&lt;/groupId&gt;&lt;evil/&gt;&amp;</groupId>"), pom.substring(0, 400));
        assertFalse(pom.contains("<evil/>"));
    }

    @Test
    void thePomDependenciesAreTheArtifactLocksRoots() {
        // One list feeds both the pom and the lock, so the verifier that compares them cannot be satisfied by luck.
        var project = Publisher.generate(variantBundle("rich"), options(ReleaseOptions.Target.SERVICE, "rich"));
        String pom = new String(project.files().get("pom.xml"), StandardCharsets.UTF_8);
        assertTrue(pom.contains("<artifactId>wayang-embed</artifactId>"));
        assertTrue(pom.contains("<artifactId>wayang-connectors</artifactId>"));
    }

    @Test
    void aNameTheModelDoesNotDefineIsAnErrorNotAnEmptyString() {
        assertThrows(TemplateEngine.TemplateException.class, () -> ReleaseTemplates.render(Map.of("packagePath", "x")));
    }

    @Test
    void lineBreaksInABundleValueCannotBreakOutOfItsLineInAnEnvFile() {
        String text = TemplateEngine.render("env", "# {{k}}={{v}}\n", Map.of("k", "K", "v", "a\r\nINJECTED=1"), s -> s.replace('\r', ' ').replace('\n', ' '));
        assertEquals("# K=a  INJECTED=1\n", text);
        var project = Publisher.generate(Json.write(hooks(PublishTest.bundle(false, false, "Hooks"))), options(ReleaseOptions.Target.SERVICE, "hooks"));
        String env = new String(project.files().get(".env.example"), StandardCharsets.UTF_8);
        assertTrue(env.contains("# WAYANG_CONFIG_NOTE=two lines & <b>\n"), env);
        assertFalse(env.contains("\nlines"), env);
    }

    // ---- operator overrides

    private static Path overrides(Map<String, String> files) throws IOException {
        Path dir = Files.createTempDirectory("wayang-templates");
        for (var e : files.entrySet()) {
            Path f = dir.resolve(e.getKey());
            Files.createDirectories(f.getParent());
            Files.writeString(f, e.getValue());
        }
        return dir;
    }

    private static String text(Publisher.Project p, String file) {
        return new String(p.files().get(file), StandardCharsets.UTF_8);
    }

    @Test
    void anOperatorsTemplateReplacesTheBuiltInOneAndTheReleaseSaysSo() throws IOException {
        Path dir = overrides(Map.of("jar/Dockerfile.mustache", "FROM acme/base\nLABEL app={{artifactId}}\nEXPOSE {{port}}\n",
                "common/README.md.mustache", "# {{title}} at {{version}}\n"));
        var project = Publisher.generate(variantBundle("plain"), options(ReleaseOptions.Target.SERVICE, "plain"), dir);
        assertEquals("FROM acme/base\nLABEL app=gold-release\nEXPOSE 9090\n", text(project, "Dockerfile"));
        assertEquals("# Gold false at 1.2.3\n", text(project, "README.md"));
        // what was not replaced is still the built-in one, byte for byte
        var plain = Publisher.generate(variantBundle("plain"), options(ReleaseOptions.Target.SERVICE, "plain"), (Path) null);
        assertEquals(text(plain, "deploy/kubernetes.yaml"), text(project, "deploy/kubernetes.yaml"));
        assertEquals(text(plain, "pom.xml"), text(project, "pom.xml"));
        String release = text(project, "src/main/resources/wayang/release.json");
        assertTrue(release.contains("jar/Dockerfile.mustache") && release.contains("common/README.md.mustache"), release);
        assertFalse(text(plain, "src/main/resources/wayang/release.json").contains("templateOverrides"));
        // a Gamelan release does not use the jar Dockerfile, so that override is not recorded for it
        var gamelan = Publisher.generate(variantBundle("plain"), options(ReleaseOptions.Target.GAMELAN, "plain"), dir);
        String gamelanRelease = text(gamelan, "src/main/resources/wayang/release.json");
        assertFalse(gamelanRelease.contains("jar/Dockerfile.mustache"), gamelanRelease);
        assertTrue(gamelanRelease.contains("common/README.md.mustache"), gamelanRelease);
    }

    @Test
    void anOverrideCannotReplaceTheCodeThePomOrAnythingUnknown() throws IOException {
        for (String name : List.of("jar/pom.xml.mustache", "gamelan/pom.xml.mustache", "common/Wiring.java.mustache", "common/Processes.java.mustache",
                "jar/App.java.mustache", "common/Agents.java.mustache", "jar/Unknown.mustache", "Dockerfile")) {
            Path dir = overrides(Map.of(name, "SECRET-LOOKING-CONTENT"));
            var ex = assertThrows(IllegalStateException.class, () -> ReleaseTemplates.Overrides.load(dir), name);
            assertTrue(ex.getMessage().contains(name), ex.getMessage());
            assertFalse(ex.getMessage().contains("SECRET-LOOKING-CONTENT"), ex.getMessage());
        }
        assertThrows(IllegalStateException.class, () -> ReleaseTemplates.Overrides.load(Path.of("/nonexistent/wayang-templates")));
    }

    @Test
    void anOverrideThatIsALinkTooBigOrNotUtf8IsRefused() throws IOException {
        Path link = overrides(Map.of());
        Path target = Files.createTempFile("wayang-target", ".txt");
        Files.createDirectories(link.resolve("jar"));
        Files.createSymbolicLink(link.resolve("jar/Dockerfile.mustache"), target);
        assertThrows(IllegalStateException.class, () -> ReleaseTemplates.Overrides.load(link));

        Path big = overrides(Map.of("jar/Dockerfile.mustache", "x".repeat(300 * 1024)));
        assertThrows(IllegalStateException.class, () -> ReleaseTemplates.Overrides.load(big));

        Path bad = overrides(Map.of());
        Files.createDirectories(bad.resolve("jar"));
        Files.write(bad.resolve("jar/Dockerfile.mustache"), new byte[] {(byte) 0xff, (byte) 0xfe, 'a'});
        assertThrows(IllegalStateException.class, () -> ReleaseTemplates.Overrides.load(bad));
    }

    @Test
    void anErrorInAnOverrideNamesTheTemplateAndLineButNoValue() throws IOException {
        Path dir = overrides(Map.of("jar/Dockerfile.mustache", "FROM x\nLABEL a={{noSuchName}}\n"));
        var ex = assertThrows(TemplateEngine.TemplateException.class,
                () -> Publisher.generate(variantBundle("plain"), options(ReleaseOptions.Target.SERVICE, "plain"), dir));
        assertTrue(ex.getMessage().contains("jar/Dockerfile.mustache") && ex.getMessage().contains("2"), ex.getMessage());
        assertFalse(ex.getMessage().contains("gold-release"), ex.getMessage());
    }
}
