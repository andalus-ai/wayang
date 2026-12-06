package tech.kayys.wayang.publish;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 */
final class ReleaseTemplates {

    private static final String ROOT = "/tech/kayys/wayang/publish/templates/";
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*(/[A-Za-z0-9][A-Za-z0-9._-]*)*");
    private static final Pattern OUTPUT = Pattern.compile("[A-Za-z0-9_.-]+(/[A-Za-z0-9_.-]+)*");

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
        Map<String, String> files = new LinkedHashMap<>();
        for (Entry e : manifest()) {
            if (!applies(e, model)) {
                continue;
            }
            String path = e.output().replace("_package_", String.valueOf(model.get("packagePath")));
            String text = TemplateEngine.render(e.template(), resource(e.template()), model, ESCAPERS.get(e.escape()));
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
