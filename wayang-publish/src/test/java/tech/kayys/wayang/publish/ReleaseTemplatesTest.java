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

    private static final String[] MIGRATED = {"Dockerfile", ".dockerignore", ".gitignore", ".env.example", "deploy/kubernetes.yaml"};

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

    private static String variantBundle(String variant) {
        return switch (variant) {
            case "plain" -> PublishTest.bundle(false, false, "Gold false");
            case "rich" -> PublishTest.bundle(true, true, "Gold true");
            case "hooks" -> Json.write(hooks(PublishTest.bundle(false, false, "Hooks")));
            default -> throw new IllegalArgumentException(variant);
        };
    }

    private static ReleaseOptions options(ReleaseOptions.Target target, String variant) {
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

    @Test
    void everyTemplatedFileIsByteForByteWhatTheJavaGeneratorsProduced() throws IOException {
        int compared = 0;
        for (ReleaseOptions.Target target : ReleaseOptions.Target.values()) {
            for (String variant : List.of("plain", "rich", "hooks")) {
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
        assertEquals(42, compared, "5 files for SERVICE and GAMELAN, 4 for STANDALONE (no deploy/kubernetes.yaml), in 3 variants");
    }

    @Test
    void theManifestIsSoundAndEveryTemplateIsUsed() throws IOException, URISyntaxException {
        List<ReleaseTemplates.Entry> entries = ReleaseTemplates.manifest();
        assertFalse(entries.isEmpty());
        Set<String> listed = new HashSet<>();
        Map<String, Object> model = ReleaseModel.of(options(ReleaseOptions.Target.SERVICE, "plain"),
                tech.kayys.wayang.embed.ReleaseBundle.parse(PublishTest.bundle(false, false, "x")), List.of());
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
    void aTemplateCannotReplaceAGeneratedFile() {
        // pom.xml is generated by Java; a manifest line for it would be refused when the project is assembled.
        assertTrue(ReleaseTemplates.manifest().stream().noneMatch(e -> e.output().equals("pom.xml") || e.output().endsWith(".java")));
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
}
