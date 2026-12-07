package tech.kayys.wayang.publish;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * The files of a release that come from templates, in the manner of a generator with a file list: {@code templates/files.manifest} says which
 * template becomes which file and under which condition, the templates are plain files next to it, and the data they read is a {@link ReleaseModel}.
 * Adding a file to a release is a template and one manifest line, not Java.
 *
 * <p>A manifest line is {@code when template output [escape]}, separated by blanks. {@code when} is {@code always} or flags of the model joined by
 * {@code &}, each optionally negated with {@code !} ({@code service&!gamelan}); a flag the model does not define is an error. {@code output} may use
 * {@code _package_} for the Java package directory. {@code escape} is {@code text} (the default: line breaks in a value become blanks) or
 * {@code xml} or {@code java} (for a string literal). Lines starting with {@code #} are comments.
 *
 * <p>An operator can replace some templates with their own ({@link Overrides}); only files that carry no executable or integrity-relevant
 * content are on that list ({@link #OVERRIDABLE_OUTPUTS}).
 */
final class ReleaseTemplates {

    private static final String ROOT = "/tech/kayys/wayang/publish/templates/";
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*(/[A-Za-z0-9][A-Za-z0-9._-]*)*");
    private static final Pattern OUTPUT = Pattern.compile("[A-Za-z0-9_.-]+(/[A-Za-z0-9_.-]+)*");

    /**
     * The files an operator's templates may replace: documentation, deployment descriptors and ignore files. Never the pom, the generated Java,
     * the dependency-verification script or the lock files: a template must not be able to weaken the release's integrity checks.
     */
    static final Set<String> OVERRIDABLE_OUTPUTS = Set.of("Dockerfile", ".dockerignore", ".gitignore", ".env.example", "deploy/kubernetes.yaml", "README.md");

    private static final int MAX_OVERRIDE_BYTES = 256 * 1024;
    private static final int MAX_OVERRIDE_FILES = 50;

    /** The operator's replacement templates, by the name of the template they replace, with the SHA-256 of each (recorded in the release manifest). */
    record Overrides(Map<String, String> texts, Map<String, String> sha256) {
        static final Overrides NONE = new Overrides(Map.of(), Map.of());

        /** From {@code WAYANG_RELEASE_TEMPLATES_DIR} (or the system property {@code wayang.release.templates.dir}); none when unset. */
        static Overrides fromEnvironment() {
            String dir = System.getenv("WAYANG_RELEASE_TEMPLATES_DIR");
            if (dir == null || dir.isBlank()) {
                dir = System.getProperty("wayang.release.templates.dir");
            }
            return dir == null || dir.isBlank() ? NONE : load(Path.of(dir.strip()));
        }

        /**
         * Reads a directory laid out like the built-in templates ({@code jar/Dockerfile.mustache}, {@code common/README.md.mustache}, ...). A file
         * that is not an overridable template, a symbolic link, a file that is too large or not UTF-8, or too many files, refuses the release;
         * the message names the file relative to the directory, never its content.
         */
        static Overrides load(Path dir) {
            if (!Files.isDirectory(dir)) {
                throw new IllegalStateException("The release templates directory (WAYANG_RELEASE_TEMPLATES_DIR) is not a directory");
            }
            Map<String, Boolean> overridable = new TreeMap<>();
            for (Entry e : manifest()) {
                overridable.merge(e.template(), OVERRIDABLE_OUTPUTS.contains(e.output()), Boolean::logicalAnd);
            }
            Map<String, String> texts = new TreeMap<>();
            Map<String, String> shas = new TreeMap<>();
            try (Stream<Path> walk = Files.walk(dir, 4)) {
                for (Path f : (Iterable<Path>) walk.filter(x -> !x.equals(dir))::iterator) {
                    String rel = dir.relativize(f).toString().replace('\\', '/');
                    if (Files.isSymbolicLink(f)) {
                        throw new IllegalStateException("Release template override '" + rel + "' is a symbolic link");
                    }
                    if (Files.isDirectory(f, LinkOption.NOFOLLOW_LINKS)) {
                        continue;
                    }
                    if (!Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS) || !Boolean.TRUE.equals(overridable.get(rel))) {
                        throw new IllegalStateException("Release template override '" + rel + "' does not replace an overridable template (those are: "
                                + overridable.entrySet().stream().filter(Map.Entry::getValue).map(Map.Entry::getKey).toList() + ")");
                    }
                    if (texts.size() >= MAX_OVERRIDE_FILES || Files.size(f) > MAX_OVERRIDE_BYTES) {
                        throw new IllegalStateException("Release template override '" + rel + "' is too large, or there are too many overrides");
                    }
                    byte[] bytes = Files.readAllBytes(f);
                    try {
                        texts.put(rel, StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString());
                    } catch (CharacterCodingException ex) {
                        throw new IllegalStateException("Release template override '" + rel + "' is not UTF-8");
                    }
                    shas.put(rel, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
                }
            } catch (IOException | java.security.NoSuchAlgorithmException ex) {
                throw new IllegalStateException("Cannot read the release templates directory", ex);
            }
            return new Overrides(Map.copyOf(texts), Map.copyOf(shas));
        }

        /** The overrides this release actually used, by template name: those whose template a manifest line of this release applies. */
        Map<String, String> used(Map<String, Object> model) {
            Map<String, String> out = new TreeMap<>();
            for (Entry e : manifest()) {
                if (applies(e, model) && sha256.containsKey(e.template())) {
                    out.put(e.template(), sha256.get(e.template()));
                }
            }
            return out;
        }
    }

    record Entry(List<String> conditions, String template, String output, String escape) {
    }

    private static final Map<String, UnaryOperator<String>> ESCAPERS = Map.of(
            "text", s -> s.replace('\r', ' ').replace('\n', ' '),
            "xml", Publisher::xmlText,
            "java", Publisher::java);

    private ReleaseTemplates() {
    }

    /** The manifest, parsed and checked. */
    static List<Entry> manifest() {
        List<Entry> out = new ArrayList<>();
        int n = 0;
        for (String raw : resource("files.manifest").split("\n", -1)) {
            n++;
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] c = line.split("\\s+");
            if (c.length < 3 || c.length > 4) {
                throw new IllegalStateException("files.manifest line " + n + ": expected 'when template output [escape]'");
            }
            if (!NAME.matcher(c[1]).matches() || !OUTPUT.matcher(c[2]).matches() || c[2].contains("..")) {
                throw new IllegalStateException("files.manifest line " + n + ": a template or output path is not valid");
            }
            String escape = c.length == 4 ? c[3] : "text";
            if (!ESCAPERS.containsKey(escape)) {
                throw new IllegalStateException("files.manifest line " + n + ": unknown escape '" + escape + "'");
            }
            List<String> when = c[0].equals("always") ? List.of() : List.of(c[0].split("&"));
            out.add(new Entry(when, c[1], c[2], escape));
        }
        return out;
    }

    /** The output path to the rendered text of every file whose condition holds for the model. */
    static Map<String, String> render(Map<String, Object> model) {
        return render(model, Overrides.NONE);
    }

    /** As {@link #render(Map)}, with the operator's templates in place of the built-in ones they replace. */
    static Map<String, String> render(Map<String, Object> model, Overrides overrides) {
        Map<String, String> files = new LinkedHashMap<>();
        for (Entry e : manifest()) {
            if (!applies(e, model)) {
                continue;
            }
            String path = e.output().replace("_package_", String.valueOf(model.get("packagePath")));
            String source = overrides.texts().containsKey(e.template()) ? overrides.texts().get(e.template()) : resource(e.template());
            String text = TemplateEngine.render(e.template(), source, model, ESCAPERS.get(e.escape()));
            if (files.put(path, text) != null) {
                throw new IllegalStateException("files.manifest renders " + path + " twice for one release");
            }
        }
        return files;
    }

    private static boolean applies(Entry e, Map<String, Object> model) {
        for (String cond : e.conditions()) {
            boolean negated = cond.startsWith("!");
            String flag = negated ? cond.substring(1) : cond;
            if (!(model.get(flag) instanceof Boolean b)) {
                throw new IllegalStateException("files.manifest uses '" + flag + "', which the release model does not define as a flag");
            }
            if (b == negated) {
                return false;
            }
        }
        return true;
    }

    static String resource(String name) {
        try (InputStream in = ReleaseTemplates.class.getResourceAsStream(ROOT + name)) {
            if (in == null) {
                throw new IllegalStateException("Missing release template " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read release template " + name, e);
        }
    }
}
