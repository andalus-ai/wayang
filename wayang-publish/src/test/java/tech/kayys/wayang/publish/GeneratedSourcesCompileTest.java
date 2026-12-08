package tech.kayys.wayang.publish;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.StringWriter;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;

/**
 * The Java sources of a generated release compile against the Wayang modules on this test's classpath. The golden tests prove the text did not
 * change; this proves the text is Java: an escaping slip, a missing import or a template that names a class that moved fails here, not in the
 * first {@code mvn package} of whoever receives the release.
 *
 * <p>Covers the jar targets (STANDALONE, SERVICE) for every variant. The Gamelan target needs the Gamelan SDK and Quarkus, which this module does not
 * depend on, so its sources are not compiled here (still checked as text by the golden tests). Only {@code src/main/java} is compiled; the pom, the
 * resources and the project as a whole are not built by this test; {@link GeneratedReleaseRunsTest} runs the compiled result.
 */
class GeneratedSourcesCompileTest {

    private static final class Source extends SimpleJavaFileObject {
        private final String code;

        Source(String name, String code) {
            super(URI.create("string:///" + name), Kind.SOURCE);
            this.code = code;
        }

        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return code;
        }
    }

    private static List<String> compile(Map<String, byte[]> files) throws IOException {
        return compile(files, Files.createTempDirectory("wayang-generated-classes"));
    }

    /** Compiles the project's {@code src/main/java} into {@code out} and returns the errors (none when it compiled). */
    static List<String> compile(Map<String, byte[]> files, Path out) throws IOException {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        assertNotNull(javac, "these tests need a JDK, not a JRE");
        List<JavaFileObject> sources = new ArrayList<>();
        files.forEach((path, bytes) -> {
            if (path.startsWith("src/main/java/") && path.endsWith(".java")) {
                sources.add(new Source(path, new String(bytes, StandardCharsets.UTF_8)));
            }
        });
        assertFalse(sources.isEmpty(), "a release has Java sources");
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        boolean ok = javac.getTask(new StringWriter(), null, diagnostics,
                List.of("-proc:none", "-nowarn", "--release", "21", "-d", out.toString(), "-cp", System.getProperty("java.class.path")), null, sources).call();
        List<String> errors = new ArrayList<>();
        for (var d : diagnostics.getDiagnostics()) {
            if (d.getKind() == Diagnostic.Kind.ERROR) {
                errors.add(d.getSource().getName() + ":" + d.getLineNumber() + ": " + d.getMessage(null));
            }
        }
        assertEquals(ok, errors.isEmpty());
        return errors;
    }

    @Test
    void theJavaOfEveryJarReleaseCompiles() throws IOException {
        int compiled = 0;
        for (var target : List.of(ReleaseOptions.Target.STANDALONE, ReleaseOptions.Target.SERVICE)) {
            for (String variant : List.of("plain", "rich", "hooks", "sub", "agentonly")) {
                var project = Publisher.generate(ReleaseTemplatesTest.variantBundle(variant), ReleaseTemplatesTest.options(target, variant));
                List<String> errors = compile(project.files());
                assertTrue(errors.isEmpty(), target + "-" + variant + ": " + errors);
                compiled++;
            }
        }
        assertEquals(10, compiled);
    }

    @Test
    void aHostileProcessIdStillGivesJavaThatCompiles() throws IOException {
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) tech.kayys.wayang.runtime.json.Json.read(PublishTest.bundle(false, false, "Hostile"));
        @SuppressWarnings("unchecked")
        List<Object> defs = (List<Object>) m.get("definitions");
        @SuppressWarnings("unchecked")
        Map<String, Object> first = new java.util.LinkedHashMap<>((Map<String, Object>) defs.get(0));
        first.put("id", "a\"b\\c");
        defs.add(first);
        var project = Publisher.generate(tech.kayys.wayang.runtime.json.Json.write(m), ReleaseTemplatesTest.options(ReleaseOptions.Target.SERVICE, "plain"));
        assertEquals(List.of(), compile(project.files()));
    }
}
