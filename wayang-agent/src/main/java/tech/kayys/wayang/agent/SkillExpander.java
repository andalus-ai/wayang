package tech.kayys.wayang.agent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Skills: reusable know-how an agent document refers to by id ({@code "skills": ["refunds"]}). A skill is a definition with
 * {@code instructions} (text added to the agent's system prompt under {@code ## Skill: <name>}), optional {@code tools} (same shape as
 * an agent's) and optional {@code requireApproval} (tool names of the skill). Expansion happens once, when the agent is loaded, and
 * yields an ordinary agent document, so guardrails, schema checks and the approval allow-list treat skill tools like the agent's own.
 *
 * <p>A skill may also declare {@code requires}: {@code [{"type": "slack", "description": "why"}]}, the connector types of tools it needs.
 * A requirement is not a grant: the skill does not add the tool, the agent author binds it (a tool of that type on the agent or on any
 * of its skills). An agent that lists the skill without such a tool fails expansion naming the skill and the type, so a skill cannot be
 * attached to an agent that would have to improvise without its tools.
 *
 * <p>Limits: at most {@value #MAX_SKILLS} skills per agent, {@value #MAX_INSTRUCTIONS} characters of instructions per skill. A tool
 * name defined twice (agent and skill, or two skills) is an error rather than a silent override.
 */
public final class SkillExpander {
    public static final int MAX_SKILLS = 8;
    public static final int MAX_INSTRUCTIONS = 20_000;
    public static final int MAX_REQUIRES = 16;
    private static final Pattern TYPE = Pattern.compile("[a-z][a-z0-9-]{0,63}");
    private static final Pattern ID = Pattern.compile("[A-Za-z][A-Za-z0-9_-]{0,63}");

    private SkillExpander() {
    }

    /** A referenced skill that the lookup could not find; the server's validation reports it as a warning (it may be in the same import). */
    public static final class MissingSkillException extends AgentSpecException {
        private static final long serialVersionUID = 1L;
        private final String skillId;

        MissingSkillException(String agent, String skillId) {
            super("Agent '" + agent + "' uses the skill '" + skillId + "', which does not exist");
            this.skillId = skillId;
        }

        public String skillId() {
            return skillId;
        }
    }

    /** True when the agent document names any skills. */
    public static boolean usesSkills(Map<String, ?> agent) {
        return agent.get("skills") instanceof List<?> l && !l.isEmpty();
    }

    /** The agent document with its skills folded in; the same document when it names none. */
    @SuppressWarnings("unchecked")
    public static Map<String, ?> expand(Map<String, ?> agent, Function<String, Map<String, ?>> lookup) {
        Object raw = agent.get("skills");
        if (raw == null) {
            return agent;
        }
        String agentId = String.valueOf(agent.get("id"));
        if (!(raw instanceof List<?> ids)) {
            throw new AgentSpecException("Agent '" + agentId + "': 'skills' must be a list of skill ids");
        }
        if (ids.isEmpty()) {
            return withoutSkills(agent);
        }
        if (ids.size() > MAX_SKILLS) {
            throw new AgentSpecException("Agent '" + agentId + "' names more than " + MAX_SKILLS + " skills");
        }
        Object rawAgentTools = agent.get("tools");
        if (rawAgentTools != null && !(rawAgentTools instanceof List<?>)) {
            throw new AgentSpecException("Agent '" + agentId + "': 'tools' must be a list");
        }
        Map<String, Object> out = new LinkedHashMap<>(withoutSkills(agent));
        StringBuilder prompt = new StringBuilder(String.valueOf(agent.get("systemPrompt") == null ? "" : agent.get("systemPrompt")));
        List<Object> tools = new ArrayList<>(agent.get("tools") instanceof List<?> t ? t : List.of());
        Set<String> toolNames = new LinkedHashSet<>();
        for (Object t : tools) {
            if (!(t instanceof Map<?, ?> tm)) {
                throw new AgentSpecException("Agent '" + agentId + "': each tool must be an object");
            }
            Object rawName = tm.get("name");
            if (!(rawName instanceof String toolName) || toolName.isBlank()) {
                throw new AgentSpecException("Agent '" + agentId + "': each tool must have a non-blank name");
            }
            if (!toolNames.add(normalizeToolName(toolName))) {
                throw new AgentSpecException("Agent '" + agentId + "': duplicate tool '" + toolName + "'");
            }
        }
        Set<String> approval = new LinkedHashSet<>();
        Object rawApproval = agent.get("requireApproval");
        if (rawApproval != null && !(rawApproval instanceof List<?>)) {
            throw new AgentSpecException("Agent '" + agentId + "': 'requireApproval' must be a list");
        }
        if (rawApproval instanceof List<?> ra) {
            for (Object entry : ra) {
                if (!(entry instanceof String approvalName) || approvalName.isBlank()) {
                    throw new AgentSpecException("Agent '" + agentId + "': each requireApproval entry must be a non-blank tool name");
                }
                if (!approval.add(approvalName)) {
                    throw new AgentSpecException("Agent '" + agentId + "': requireApproval names '" + approvalName + "' more than once");
                }
            }
        }
        Set<String> seen = new LinkedHashSet<>();
        Map<String, String> required = new LinkedHashMap<>(); // "skill/type" -> type, in order
        for (Object o : ids) {
            if (!(o instanceof String id) || !ID.matcher(id).matches()) {
                throw new AgentSpecException("Agent '" + agentId + "': a skill id must match " + ID.pattern());
            }
            if (!seen.add(id)) {
                throw new AgentSpecException("Agent '" + agentId + "' names the skill '" + id + "' twice");
            }
            Map<String, ?> skill = lookup == null ? null : lookup.apply(id);
            if (skill == null) {
                throw new MissingSkillException(agentId, id);
            }
            if (!id.equals(skill.get("id"))) {
                throw new AgentSpecException("Agent '" + agentId + "': skill lookup for '" + id
                        + "' returned a different skill identity");
            }
            check(skill);
            String name = skill.get("name") instanceof String n && !n.isBlank() ? n : id;
            prompt.append(prompt.isEmpty() ? "" : "\n\n").append("## Skill: ").append(name).append('\n').append(((String) skill.get("instructions")).strip());
            if (skill.get("tools") instanceof List<?> st) {
                for (Object t : st) {
                    String tn = String.valueOf(((Map<?, ?>) t).get("name"));
                    if (!toolNames.add(normalizeToolName(tn))) {
                        throw new AgentSpecException("Agent '" + agentId + "': the tool '" + tn + "' of the skill '" + id + "' is already defined");
                    }
                    tools.add(t);
                }
            }
            if (skill.get("requireApproval") instanceof List<?> ra) {
                ra.forEach(x -> approval.add(String.valueOf(x)));
            }
            for (String type : requiredTypes(skill)) {
                required.put(id + "/" + type, type);
            }
        }
        Set<String> bound = new LinkedHashSet<>();
        for (Object t : tools) {
            if (t instanceof Map<?, ?> tm && tm.get("type") != null) {
                bound.add(String.valueOf(tm.get("type")));
            }
        }
        for (Map.Entry<String, String> r : required.entrySet()) {
            if (!bound.contains(r.getValue())) {
                throw new AgentSpecException("Agent '" + agentId + "': the skill '" + r.getKey().substring(0, r.getKey().indexOf('/'))
                        + "' requires a tool of type '" + r.getValue() + "', which the agent does not have");
            }
        }
        out.put("systemPrompt", prompt.toString());
        out.put("tools", tools);
        out.put("requireApproval", new ArrayList<>(approval));
        return out;
    }

    /** Validates a skill document on its own. */
    public static void check(Map<String, ?> skill) {
        Object id = skill.get("id");
        if (!(id instanceof String s) || !ID.matcher(s).matches()) {
            throw new AgentSpecException("A skill id must match " + ID.pattern());
        }
        if (!(skill.get("instructions") instanceof String ins) || ins.isBlank()) {
            throw new AgentSpecException("Skill '" + id + "' needs instructions");
        }
        if (ins.length() > MAX_INSTRUCTIONS) {
            throw new AgentSpecException("Skill '" + id + "': instructions are longer than " + MAX_INSTRUCTIONS + " characters");
        }
        Set<String> names = new LinkedHashSet<>();
        Object tools = skill.get("tools");
        if (tools != null && !(tools instanceof List)) {
            throw new AgentSpecException("Skill '" + id + "': 'tools' must be a list");
        }
        for (Object t : tools == null ? List.of() : (List<?>) tools) {
            if (!(t instanceof Map<?, ?> tm) || !(tm.get("name") instanceof String n) || n.isBlank()) {
                throw new AgentSpecException("Skill '" + id + "': each tool must be an object with a name");
            }
            if (!names.add(normalizeToolName(n))) {
                throw new AgentSpecException("Skill '" + id + "': the tool '" + n + "' duplicates another tool name");
            }
        }
        requiredTypes(skill);
        Object rawApproval = skill.get("requireApproval");
        if (rawApproval instanceof List<?> ra) {
            Set<String> approvals = new LinkedHashSet<>();
            for (Object x : ra) {
                if (!(x instanceof String approvalName) || approvalName.isBlank()) {
                    throw new AgentSpecException("Skill '" + id + "': each requireApproval entry must be a non-blank tool name");
                }
                if (!approvals.add(approvalName)) {
                    throw new AgentSpecException("Skill '" + id + "': requireApproval names '" + approvalName + "' more than once");
                }
                if (!names.contains(normalizeToolName(approvalName))) {
                    throw new AgentSpecException("Skill '" + id + "': requireApproval names '" + approvalName + "', which is not one of its tools");
                }
            }
        } else if (rawApproval != null) {
            throw new AgentSpecException("Skill '" + id + "': 'requireApproval' must be a list");
        }
    }

    /** The connector types a skill requires; validates the shape. */
    private static List<String> requiredTypes(Map<String, ?> skill) {
        Object r = skill.get("requires");
        if (r == null) {
            return List.of();
        }
        Object id = skill.get("id");
        if (!(r instanceof List<?> l)) {
            throw new AgentSpecException("Skill '" + id + "': 'requires' must be a list");
        }
        if (l.size() > MAX_REQUIRES) {
            throw new AgentSpecException("Skill '" + id + "' requires more than " + MAX_REQUIRES + " tool types");
        }
        List<String> out = new ArrayList<>();
        for (Object x : l) {
            if (!(x instanceof Map<?, ?> m) || !(m.get("type") instanceof String t) || !TYPE.matcher(t).matches()) {
                throw new AgentSpecException("Skill '" + id + "': each requirement must be an object with a connector 'type' like \"slack\"");
            }
            if (!out.contains(t)) {
                out.add(t);
            }
        }
        return out;
    }

    private static String normalizeToolName(String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }

    private static Map<String, ?> withoutSkills(Map<String, ?> agent) {
        Map<String, Object> m = new LinkedHashMap<>(agent);
        m.remove("skills");
        return m;
    }
}
