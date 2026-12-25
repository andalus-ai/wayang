package tech.kayys.wayang.publish;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * A small, strict subset of Mustache for the files of a generated release. Logic-less: a template can test a flag, loop over a list and read
 * values, nothing else. It reads from maps and lists only (never objects by reflection) and every limit below is enforced, so neither a template
 * nor the data poured into it can make it run away.
 *
 * <p>Supported: {@code {{name}}} (escaped by the file's escaper), {@code {{{name}}}} and {@code {{&name}}} (raw, for fragments the generator built
 * itself, never for tenant text), {@code {{a.b}}}, {@code {{.}}}, sections {@code {{#x}}...{{/x}}} over a boolean, a list or a map, inverted
 * sections {@code {{^x}}...{{/x}}}, and comments {@code {{! ...}}}. A tag alone on its line leaves no blank line behind, as in the Mustache spec.
 *
 * <p>Deliberately strict: a name that is not in the data is an error (a typo must fail the release, not render nothing), a value must be text,
 * a number or a boolean to be printed, and a section needs a boolean, a list or a map. Partials, delimiter changes and lambdas are not supported
 * and are refused with a message.
 */
final class TemplateEngine {

    static final int MAX_TEMPLATE_CHARS = 256 * 1024;
    static final int MAX_OUTPUT_CHARS = 4 * 1024 * 1024;
    static final int MAX_DEPTH = 16;
    static final int MAX_ITERATIONS = 100_000;

    /** A template that is malformed or does not fit its data; the message names the template and line, never a value. */
    static final class TemplateException extends RuntimeException {
        TemplateException(String message) {
            super(message);
        }
    }

    private sealed interface Node permits Text, Var, Section {
    }

    private record Text(String text) implements Node {
    }

    private record Var(String name, boolean raw, int line) implements Node {
    }

    private record Section(String name, boolean inverted, int line, List<Node> children) implements Node {
    }

    private record Tag(String kind, String name, int start, int end, int line) {
    }

    private final String name;
    private final List<Node> nodes;

    TemplateEngine(String name, String template) {
        this.name = name;
        if (template.length() > MAX_TEMPLATE_CHARS) {
            throw new TemplateException("Template " + name + " is larger than " + MAX_TEMPLATE_CHARS + " characters");
        }
        this.nodes = parse(template);
    }

    static String render(String name, String template, Map<String, Object> model, UnaryOperator<String> escaper) {
        return new TemplateEngine(name, template).render(model, escaper);
    }

    // ------------------------------------------------------------------ parsing

    private List<Node> parse(String t) {
        List<Tag> tags = tags(t);
        // Where each tag's own text ends, after the whitespace and the line break of a tag that stands alone on its line.
        int[] textEnd = new int[tags.size()];
        int[] textStart = new int[tags.size() + 1];
        int cursor = 0;
        for (int i = 0; i < tags.size(); i++) {
            Tag g = tags.get(i);
            textStart[i] = cursor;
            textEnd[i] = g.start();
            cursor = g.end();
            if (standalone(g) && aloneOnLine(t, g)) {
                int ls = g.start();
                while (ls > 0 && (t.charAt(ls - 1) == ' ' || t.charAt(ls - 1) == '\t')) {
                    ls--;
                }
                textEnd[i] = ls;
                int e = g.end();
                while (e < t.length() && (t.charAt(e) == ' ' || t.charAt(e) == '\t')) {
                    e++;
                }
                if (e < t.length() && t.charAt(e) == '\r') {
                    e++;
                }
                if (e < t.length() && t.charAt(e) == '\n') {
                    e++;
                }
                cursor = e;
            }
        }
        textStart[tags.size()] = cursor;

        Deque<Section> open = new ArrayDeque<>();
        List<Node> root = new ArrayList<>();
        List<Node> into = root;
        for (int i = 0; i <= tags.size(); i++) {
            int to = i < tags.size() ? textEnd[i] : t.length();
            if (to > textStart[i]) {
                into.add(new Text(t.substring(textStart[i], to)));
            }
            if (i == tags.size()) {
                break;
            }
            Tag g = tags.get(i);
            switch (g.kind()) {
                case "!" -> {
                }
                case "var" -> into.add(new Var(g.name(), false, g.line()));
                case "raw" -> into.add(new Var(g.name(), true, g.line()));
                case "#", "^" -> {
                    if (open.size() >= MAX_DEPTH) {
                        throw error(g.line(), "sections are nested more than " + MAX_DEPTH + " deep");
                    }
                    Section s = new Section(g.name(), g.kind().equals("^"), g.line(), new ArrayList<>());
                    into.add(s);
                    open.push(s);
                    into = s.children();
                }
                case "/" -> {
                    if (open.isEmpty() || !open.peek().name().equals(g.name())) {
                        throw error(g.line(), "{{/" + g.name() + "}} closes a section that is not open");
                    }
                    open.pop();
                    into = open.isEmpty() ? root : open.peek().children();
                }
                default -> throw error(g.line(), "unsupported tag");
            }
        }
        if (!open.isEmpty()) {
            throw error(open.peek().line(), "section '" + open.peek().name() + "' is never closed");
        }
        return root;
    }

    private static boolean standalone(Tag g) {
        return g.kind().equals("#") || g.kind().equals("^") || g.kind().equals("/") || g.kind().equals("!");
    }

    /** True when only blanks stand before the tag on its line and only blanks follow it, and no other tag shares the line. */
    private static boolean aloneOnLine(String t, Tag g) {
        int s = g.start();
        while (s > 0 && (t.charAt(s - 1) == ' ' || t.charAt(s - 1) == '\t')) {
            s--;
        }
        if (s > 0 && t.charAt(s - 1) != '\n') {
            return false;
        }
        int e = g.end();
        while (e < t.length() && (t.charAt(e) == ' ' || t.charAt(e) == '\t')) {
            e++;
        }
        if (e < t.length() && t.charAt(e) == '\r') {
            e++;
        }
        return e >= t.length() || t.charAt(e) == '\n';
    }

    private List<Tag> tags(String t) {
        List<Tag> out = new ArrayList<>();
        int i = 0;
        int line = 1;
        while (true) {
            int open = t.indexOf("{{", i);
            if (open < 0) {
                break;
            }
            line += count(t, i, open);
            boolean triple = t.startsWith("{{{", open);
            String close = triple ? "}}}" : "}}";
            int bodyStart = open + (triple ? 3 : 2);
            int end = t.indexOf(close, bodyStart);
            if (end < 0) {
                throw error(line, "a tag is never closed");
            }
            String body = t.substring(bodyStart, end).strip();
            int after = end + close.length();
            String kind;
            String tagName = body;
            if (triple) {
                kind = "raw";
            } else if (body.startsWith("!")) {
                kind = "!";
                tagName = "";
            } else if (body.startsWith("#") || body.startsWith("^") || body.startsWith("/")) {
                kind = body.substring(0, 1);
                tagName = body.substring(1).strip();
            } else if (body.startsWith("&")) {
                kind = "raw";
                tagName = body.substring(1).strip();
            } else if (body.startsWith(">")) {
                throw error(line, "partials are not supported");
            } else if (body.startsWith("=")) {
                throw error(line, "changing the delimiters is not supported");
            } else {
                kind = "var";
            }
            if (!kind.equals("!") && !validName(tagName)) {
                throw error(line, "a tag has no valid name");
            }
            out.add(new Tag(kind, tagName, open, after, line));
            line += count(t, open, after);
            i = after;
        }
        return out;
    }

    private static boolean validName(String n) {
        if (n.equals(".")) {
            return true;
        }
        if (n.isEmpty() || n.length() > 100) {
            return false;
        }
        for (String part : n.split("\\.", -1)) {
            if (part.isEmpty() || !part.chars().allMatch(c -> Character.isLetterOrDigit(c) || c == '_' || c == '-')) {
                return false;
            }
        }
        return true;
    }

    private static int count(String t, int from, int to) {
        int n = 0;
        for (int i = from; i < to; i++) {
            if (t.charAt(i) == '\n') {
                n++;
            }
        }
        return n;
    }

    private TemplateException error(int line, String message) {
        return new TemplateException("Template " + name + ", line " + line + ": " + message);
    }

    // ------------------------------------------------------------------ rendering

    String render(Map<String, Object> model, UnaryOperator<String> escaper) {
        StringBuilder out = new StringBuilder();
        Deque<Object> context = new ArrayDeque<>();
        context.push(model);
        int[] iterations = {0};
        emit(nodes, context, escaper, out, iterations);
        return out.toString();
    }

    private void emit(List<Node> list, Deque<Object> context, UnaryOperator<String> escaper, StringBuilder out, int[] iterations) {
        for (Node n : list) {
            switch (n) {
                case Text x -> append(out, x.text());
                case Var v -> {
                    Object value = lookup(context, v.name(), v.line());
                    if (!(value instanceof CharSequence || value instanceof Number || value instanceof Boolean || value instanceof Enum<?>)) {
                        throw error(v.line(), "'" + v.name() + "' is not text, a number or a boolean and cannot be printed");
                    }
                    String s = String.valueOf(value);
                    append(out, v.raw() ? s : escaper.apply(s));
                }
                case Section s -> {
                    Object value = lookup(context, s.name(), s.line());
                    if (value instanceof Boolean b) {
                        if (b != s.inverted()) {
                            emit(s.children(), context, escaper, out, iterations);
                        }
                    } else if (value instanceof Collection<?> c) {
                        if (s.inverted()) {
                            if (c.isEmpty()) {
                                emit(s.children(), context, escaper, out, iterations);
                            }
                        } else {
                            for (Object item : c) {
                                if (++iterations[0] > MAX_ITERATIONS) {
                                    throw error(s.line(), "more than " + MAX_ITERATIONS + " loop iterations");
                                }
                                context.push(item);
                                try {
                                    emit(s.children(), context, escaper, out, iterations);
                                } finally {
                                    context.pop();
                                }
                            }
                        }
                    } else if (value instanceof Map<?, ?> && !s.inverted()) {
                        context.push(value);
                        try {
                            emit(s.children(), context, escaper, out, iterations);
                        } finally {
                            context.pop();
                        }
                    } else if (!(value instanceof Map<?, ?>)) {
                        throw error(s.line(), "'" + s.name() + "' is not a boolean, a list or a map and cannot open a section");
                    }
                }
            }
        }
    }

    private void append(StringBuilder out, String s) {
        if (out.length() + s.length() > MAX_OUTPUT_CHARS) {
            throw new TemplateException("Template " + name + " produces more than " + MAX_OUTPUT_CHARS + " characters");
        }
        out.append(s);
    }

    private Object lookup(Deque<Object> context, String path, int line) {
        if (path.equals(".")) {
            return context.peek();
        }
        String[] parts = path.split("\\.");
        Object current = null;
        boolean found = false;
        for (Object scope : context) { // innermost first
            if (scope instanceof Map<?, ?> m && m.containsKey(parts[0])) {
                current = m.get(parts[0]);
                found = true;
                break;
            }
        }
        if (!found) {
            throw error(line, "'" + parts[0] + "' is not in the data");
        }
        for (int i = 1; i < parts.length; i++) {
            if (current instanceof Map<?, ?> m && m.containsKey(parts[i])) {
                current = m.get(parts[i]);
            } else {
                throw error(line, "'" + String.join(".", java.util.Arrays.copyOfRange(parts, 0, i + 1)) + "' is not in the data");
            }
        }
        if (current == null) {
            throw error(line, "'" + path + "' has no value");
        }
        return current;
    }
}
