package tech.kayys.wayang.runtime;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * What the authoring tools show about one connector type that an agent or skill can use as a tool: a label, a category and an optional
 * starting tool ({@link Template}). It is metadata only: the executable is the connector registered under {@link #type()}.
 * A template never carries a credential; it uses {@code ${secret:NAME}} references.
 *
 * @param source {@code built-in} or the id of the extension that contributed it (set by the catalog, not by the contributor)
 */
public record ToolType(String type, String displayName, String description, String category, String icon, String source,
        Template template) {

    static final Pattern TYPE = Pattern.compile("[a-z][a-z0-9-]{0,63}");
    static final Pattern TOOL_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_-]{0,63}");
    private static final int MAX_TEXT = 500;

    /**
     * A starting point for a tool of this type: {@code config} is the connector config, {@code parameters} the JSON-schema subset the model fills,
     * {@code needsApproval} whether the tool starts out requiring a person's approval (set it for tools with outward side effects).
     */
    public record Template(String name, String description, Map<String, Object> config, Map<String, Object> parameters, boolean needsApproval) {

        /** A template whose calls need no human approval. */
        public Template(String name, String description, Map<String, Object> config, Map<String, Object> parameters) {
            this(name, description, config, parameters, false);
        }

        public Template {
            if (name == null || !TOOL_NAME.matcher(name).matches()) {
                throw new IllegalArgumentException("Tool template name must be 1-64 letters, digits, '_' or '-': " + name);
            }
            description = text(description);
            config = config == null ? Map.of() : Map.copyOf(config);
            parameters = parameters == null ? Map.of() : Map.copyOf(parameters);
            // a literal credential in a template would be copied into every agent that uses it
            String bad = Credentials.literalIn(config);
            if (bad != null) {
                throw new IllegalArgumentException("Tool template config '" + bad + "' looks like a credential: use ${secret:NAME}");
            }
        }
    }

    public ToolType {
        if (type == null || !TYPE.matcher(type).matches()) {
            throw new IllegalArgumentException("Tool type must be lowercase letters, digits and '-': " + type);
        }
        displayName = displayName == null || displayName.isBlank() ? type : text(displayName);
        description = text(description);
        category = category == null || category.isBlank() ? "Other" : text(category);
        icon = icon == null || icon.isBlank() ? null : text(icon);
        source = source == null || source.isBlank() ? "built-in" : text(source);
    }

    /** A type with no metadata beyond its name. */
    public static ToolType plain(String type) {
        return new ToolType(type, type, "", "Other", null, "built-in", null);
    }

    public ToolType withSource(String id) {
        return new ToolType(type, displayName, description, category, icon, id, template);
    }

    static String text(String s) {
        String t = s == null ? "" : s.strip();
        return t.length() > MAX_TEXT ? t.substring(0, MAX_TEXT) : t;
    }
}
