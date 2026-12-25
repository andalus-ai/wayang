package tech.kayys.wayang.publish;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;

/** The release template engine: a strict, logic-less Mustache subset with bounded work. */
class TemplateEngineTest {

    private static final UnaryOperator<String> NONE = s -> s;
    private static final UnaryOperator<String> BRACKETS = s -> s.replace("<", "&lt;").replace(">", "&gt;");

    private static String render(String t, Map<String, Object> m) {
        return TemplateEngine.render("t", t, m, NONE);
    }

    private static Map<String, Object> model(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private static TemplateEngine.TemplateException fails(String t, Map<String, Object> m) {
        return assertThrows(TemplateEngine.TemplateException.class, () -> render(t, m));
    }

    @Test
    void variablesAreEscapedByTheFileAndRawOnlyWhenAskedFor() {
        Map<String, Object> m = model("a", "<x>", "n", 8080, "b", true);
        assertEquals("&lt;x&gt; 8080 true", TemplateEngine.render("t", "{{a}} {{n}} {{b}}", m, BRACKETS));
        assertEquals("<x> <x>", TemplateEngine.render("t", "{{{a}}} {{&a}}", m, BRACKETS));
    }

    @Test
    void dottedNamesAndTheCurrentItem() {
        Map<String, Object> m = model("o", model("p", model("q", "deep")), "xs", List.of("a", "b"));
        assertEquals("deep", render("{{o.p.q}}", m));
        assertEquals("a,b,", render("{{#xs}}{{.}},{{/xs}}", m));
    }

    @Test
    void flagsLoopsAndInvertedSections() {
        Map<String, Object> m = model("yes", true, "no", false, "items", List.of(model("n", "1"), model("n", "2")), "none", List.of());
        assertEquals("Y", render("{{#yes}}Y{{/yes}}{{#no}}N{{/no}}", m));
        assertEquals("N", render("{{^yes}}Y{{/yes}}{{^no}}N{{/no}}", m));
        assertEquals("[1][2]", render("{{#items}}[{{n}}]{{/items}}", m));
        assertEquals("empty", render("{{#none}}x{{/none}}{{^none}}empty{{/none}}", m));
        assertEquals("", render("{{^items}}never{{/items}}", m));
    }

    @Test
    void aLoopBodySeesTheOuterNamesToo() {
        Map<String, Object> m = model("host", "h", "items", List.of(model("n", "1"), model("n", "2")));
        assertEquals("1@h,2@h,", render("{{#items}}{{n}}@{{host}},{{/items}}", m));
    }

    @Test
    void aMapOpensASectionAsAScope() {
        assertEquals("v", render("{{#o}}{{k}}{{/o}}", model("o", model("k", "v"))));
    }

    @Test
    void aTagAloneOnItsLineLeavesNoBlankLine() {
        String t = "a\n{{#yes}}\nb\n{{/yes}}\n{{#no}}\nc\n{{/no}}\n  {{! note }}\nd\n";
        assertEquals("a\nb\nd\n", render(t, model("yes", true, "no", false)));
        assertEquals("1\n2\n", render("{{#xs}}\n{{.}}\n{{/xs}}\n", model("xs", List.of("1", "2"))));
    }

    @Test
    void aTagBesideTextKeepsItsLine() {
        assertEquals("a   b\n", render("a {{#yes}} {{/yes}} b\n", model("yes", true)));
        assertEquals("x\n", render("{{#yes}}x{{/yes}}\n", model("yes", true)));
    }

    @Test
    void crlfLinesAreStandaloneToo() {
        assertEquals("a\r\nb\r\n", render("a\r\n{{#yes}}\r\nb\r\n{{/yes}}\r\n", model("yes", true)));
    }

    @Test
    void anUnknownNameFailsInsteadOfRenderingNothing() {
        var e = fails("line\n{{typo}}", model("a", "x"));
        assertTrue(e.getMessage().contains("line 2") && e.getMessage().contains("typo"), e.getMessage());
        fails("{{#typo}}x{{/typo}}", model("a", "x"));
        fails("{{a.nope}}", model("a", model("b", "x")));
    }

    @Test
    void aValueThatCannotBePrintedOrOpenASectionIsAnError() {
        fails("{{o}}", model("o", model("k", "v")));
        fails("{{l}}", model("l", List.of("a")));
        fails("{{#s}}x{{/s}}", model("s", "text"));
        fails("{{n}}", model("n", null));
    }

    @Test
    void malformedTemplatesAreRefusedWithTheLine() {
        assertTrue(fails("a\n{{#x}}\nb", model("x", true)).getMessage().contains("line 2"));
        fails("{{/x}}", model("x", true));
        fails("{{#a}}{{/b}}", model("a", true, "b", true));
        fails("{{unclosed", model());
        fails("{{}}", model());
        fails("{{a b}}", model("a", "x"));
    }

    @Test
    void unsupportedFeaturesAreRefusedNotIgnored() {
        assertTrue(fails("{{> partial}}", model()).getMessage().contains("partials"));
        assertTrue(fails("{{=<% %>=}}", model()).getMessage().contains("delimiters"));
    }

    @Test
    void valuesAreDataNotTemplate() {
        assertEquals("{{secret}} and {{#x}}", render("{{v}}", model("v", "{{secret}} and {{#x}}")));
    }

    @Test
    void theErrorNamesTheTemplateAndNeverTheValue() {
        Map<String, Object> m = model("password", "hunter2", "l", List.of("hunter2"));
        var e = assertThrows(TemplateEngine.TemplateException.class, () -> TemplateEngine.render("dockerfile", "{{l}}", m, NONE));
        assertTrue(e.getMessage().contains("dockerfile"));
        assertFalse(e.getMessage().contains("hunter2"), e.getMessage());
    }

    @Test
    void sectionsMayNotNestWithoutLimit() {
        StringBuilder t = new StringBuilder();
        for (int i = 0; i <= TemplateEngine.MAX_DEPTH; i++) {
            t.append("{{#a}}");
        }
        fails(t.toString(), model("a", true));
    }

    @Test
    void theTemplateTheOutputAndTheLoopsAreBounded() {
        fails("x".repeat(TemplateEngine.MAX_TEMPLATE_CHARS + 1), model());
        fails("{{#xs}}{{.}}{{/xs}}", model("xs", java.util.Collections.nCopies(TemplateEngine.MAX_ITERATIONS + 1, "a")));
        // 4 MiB of output from a small template: a long value repeated by a loop
        List<String> big = new ArrayList<>(java.util.Collections.nCopies(10, "y".repeat(1_000_000)));
        fails("{{#xs}}{{.}}{{/xs}}", model("xs", big));
    }

    @Test
    void itReadsMapsOnlyNotObjects() {
        record Secretive(String value) {
        }
        fails("{{o.value}}", model("o", new Secretive("x")));
    }
}
