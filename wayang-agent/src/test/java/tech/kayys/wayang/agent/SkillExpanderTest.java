package tech.kayys.wayang.agent;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

class SkillExpanderTest {
    private static final Map<String, Object> REFUNDS = Map.of("id", "refunds", "name", "Refund policy",
            "instructions", "Refunds over 100 need approval.\nBe brief.",
            "tools", List.of(Map.of("name", "issue_refund", "type", "http", "description", "Refund", "config", Map.of("url", "https://pay.example/refund"))),
            "requireApproval", List.of("issue_refund"));
    private static final Map<String, Object> TONE = Map.of("id", "tone", "instructions", "Be warm.");
    private static final Function<String, Map<String, ?>> SKILLS = id -> switch (id) {
        case "refunds" -> REFUNDS;
        case "tone" -> TONE;
        default -> null;
    };

    private static Map<String, Object> agent(Object skills) {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("id", "support");
        a.put("model", "openai/m");
        a.put("systemPrompt", "You help customers.");
        a.put("tools", List.of(Map.of("name", "lookup", "type", "http")));
        if (skills != null) a.put("skills", skills);
        return a;
    }

    @Test
    void noSkillsLeavesTheAgentAlone() {
        var a = agent(null);
        assertSame(a, SkillExpander.expand(a, SKILLS));
        assertEquals(1, AgentSpecLoader.fromMap(agent(List.of()), SKILLS).tools().size(), "an empty list is the same as none");
    }

    @Test
    void skillsAreFoldedIntoThePromptToolsAndApprovals() {
        AgentSpec s = AgentSpecLoader.fromMap(agent(List.of("refunds", "tone")), SKILLS);
        assertTrue(s.systemPrompt().startsWith("You help customers.\n\n## Skill: Refund policy\nRefunds over 100 need approval.\nBe brief."), s.systemPrompt());
        assertTrue(s.systemPrompt().contains("\n\n## Skill: tone\nBe warm."), "a skill without a name is titled by its id");
        assertEquals(List.of("lookup", "issue_refund"), s.tools().stream().map(AgentSpec.Tool::name).toList());
        assertEquals(List.of("issue_refund"), s.requireApproval());
    }

    @Test
    void anAgentWithoutAPromptStillGetsTheSkillText() {
        var a = agent(List.of("tone"));
        a.remove("systemPrompt");
        assertEquals("## Skill: tone\nBe warm.", AgentSpecLoader.fromMap(a, SKILLS).systemPrompt());
    }

    @Test
    void problemsAreClearErrorsNotSilentChoices() {
        var missing = assertThrows(SkillExpander.MissingSkillException.class, () -> AgentSpecLoader.fromMap(agent(List.of("nope")), SKILLS));
        assertEquals("nope", missing.skillId());
        assertThrows(AgentSpecException.class, () -> AgentSpecLoader.fromMap(agent(List.of("tone", "tone")), SKILLS));
        assertThrows(AgentSpecException.class, () -> AgentSpecLoader.fromMap(agent("tone"), SKILLS));
        assertThrows(AgentSpecException.class, () -> AgentSpecLoader.fromMap(agent(List.of("bad id!")), SKILLS));
        assertThrows(AgentSpecException.class, () -> AgentSpecLoader.fromMap(agent(List.of("a", "b", "c", "d", "e", "f", "g", "h", "i")), id -> TONE));
        // a skill tool that collides with the agent's own tool
        var clash = Map.<String, Object>of("id", "clash", "instructions", "x", "tools", List.of(Map.of("name", "lookup", "type", "http")));
        var e = assertThrows(AgentSpecException.class, () -> AgentSpecLoader.fromMap(agent(List.of("clash")), id -> clash));
        assertTrue(e.getMessage().contains("'lookup'"), e.getMessage());
        // plain fromMap refuses to ignore skills
        assertThrows(AgentSpecException.class, () -> AgentSpecLoader.fromMap(agent(List.of("tone"))));
    }

    @Test
    void expansionRejectsMismatchedSkillIdentityAndAmbiguousToolNames() {
        var mismatched = Map.<String, Object>of("id", "other", "instructions", "Do something.");
        var identityError = assertThrows(AgentSpecException.class,
                () -> AgentSpecLoader.fromMap(agent(List.of("tone")), id -> mismatched));
        assertTrue(identityError.getMessage().contains("different skill identity"));

        var caseClash = Map.<String, Object>of("id", "clash", "instructions", "x",
                "tools", List.of(Map.of("name", "LOOKUP", "type", "http")));
        var clashError = assertThrows(AgentSpecException.class,
                () -> AgentSpecLoader.fromMap(agent(List.of("clash")), id -> caseClash));
        assertTrue(clashError.getMessage().contains("LOOKUP"));

        var paddedClash = Map.<String, Object>of("id", "clash", "instructions", "x",
                "tools", List.of(Map.of("name", " lookup ", "type", "http")));
        assertThrows(AgentSpecException.class,
                () -> AgentSpecLoader.fromMap(agent(List.of("clash")), id -> paddedClash));

        var agentDuplicate = agent(List.of("tone"));
        agentDuplicate.put("tools", List.of(
                Map.of("name", "lookup", "type", "http"),
                Map.of("name", " LOOKUP ", "type", "http")));
        assertThrows(AgentSpecException.class, () -> AgentSpecLoader.fromMap(agentDuplicate, SKILLS));
    }

    @Test
    void agentToolNamesAreUnambiguousEvenWithoutSkills() {
        var duplicate = agent(null);
        duplicate.put("tools", List.of(
                Map.of("name", "lookup", "type", "http"),
                Map.of("name", " LOOKUP ", "type", "http")));
        assertThrows(AgentSpecException.class, () -> AgentSpecLoader.fromMap(duplicate));
    }

    @Test
    void malformedApprovalListsFailClosedInsteadOfBeingSilentlyDropped() {
        var badAgent = agent(List.of("tone"));
        badAgent.put("requireApproval", "lookup");
        assertThrows(AgentSpecException.class, () -> AgentSpecLoader.fromMap(badAgent, SKILLS));

        var badEntry = agent(List.of("tone"));
        badEntry.put("requireApproval", java.util.Arrays.asList((Object) null));
        assertThrows(AgentSpecException.class, () -> AgentSpecLoader.fromMap(badEntry, SKILLS));

        var badTools = agent(List.of("tone"));
        badTools.put("tools", "lookup");
        assertThrows(AgentSpecException.class, () -> AgentSpecLoader.fromMap(badTools, SKILLS));

        var duplicate = agent(List.of("tone"));
        duplicate.put("requireApproval", List.of("lookup", "lookup"));
        assertThrows(AgentSpecException.class, () -> AgentSpecLoader.fromMap(duplicate, SKILLS));

        var badSkill = Map.<String, Object>of("id", "tone", "instructions", "Be warm.",
                "requireApproval", "ghost");
        assertThrows(AgentSpecException.class,
                () -> AgentSpecLoader.fromMap(agent(List.of("tone")), id -> badSkill));
    }

    @Test
    void aSkillIsValidatedOnItsOwn() {
        SkillExpander.check(REFUNDS);
        assertThrows(AgentSpecException.class, () -> SkillExpander.check(Map.of("id", "x")));
        assertThrows(AgentSpecException.class, () -> SkillExpander.check(Map.of("id", "x", "instructions", " ")));
        assertThrows(AgentSpecException.class, () -> SkillExpander.check(Map.of("id", "x", "instructions", "y".repeat(SkillExpander.MAX_INSTRUCTIONS + 1))));
        assertThrows(AgentSpecException.class, () -> SkillExpander.check(Map.of("id", "x", "instructions", "y", "requireApproval", List.of("ghost"))));
        assertThrows(AgentSpecException.class, () -> SkillExpander.check(Map.of("id", "x", "instructions", "y",
                "tools", List.of(Map.of("name", "t"), Map.of("name", "t")))));
    }

    private static Map<String, Object> crm(Object requires) {
        Map<String, Object> m = new LinkedHashMap<>(Map.of("id", "crm", "instructions", "Look the customer up first."));
        if (requires != null) m.put("requires", requires);
        return m;
    }

    private static Function<String, Map<String, ?>> only(Map<String, Object> skill) {
        return id -> id.equals("crm") ? skill : null;
    }

    @Test
    void aRequirementIsMetByAnAgentToolOrAToolOfAnotherSkillButNeverGranted() {
        var need = crm(List.of(Map.of("type", "http", "description", "to read the CRM")));
        // the agent binds an http tool (agent() has one)
        assertEquals(1, AgentSpecLoader.fromMap(agent(List.of("crm")), only(need)).tools().size(), "nothing is added for a requirement");

        var bare = new LinkedHashMap<>(agent(List.of("crm")));
        bare.put("tools", List.of());
        var e = assertThrows(AgentSpecException.class, () -> AgentSpecLoader.fromMap(bare, only(need)));
        assertTrue(e.getMessage().contains("'crm'") && e.getMessage().contains("'http'") && e.getMessage().contains("'support'"), e.getMessage());
        assertFalse(e instanceof SkillExpander.MissingSkillException, "an unmet requirement is an error, not the import-order warning");

        // another skill's tool counts
        Function<String, Map<String, ?>> both = id -> switch (id) {
            case "crm" -> need;
            case "refunds" -> REFUNDS;
            default -> null;
        };
        var viaSkill = new LinkedHashMap<>(agent(List.of("crm", "refunds")));
        viaSkill.put("tools", List.of());
        assertEquals(1, AgentSpecLoader.fromMap(viaSkill, both).tools().size());
    }

    @Test
    void requiresIsValidatedAndBounded() {
        for (Object bad : new Object[] {"slack", List.of("slack"), List.of(Map.of("type", "Not A Type")), List.of(Map.of("name", "x"))}) {
            assertThrows(AgentSpecException.class, () -> SkillExpander.check(crm(bad)), String.valueOf(bad));
        }
        var many = new java.util.ArrayList<Object>();
        for (int i = 0; i <= SkillExpander.MAX_REQUIRES; i++) many.add(Map.of("type", "t" + i));
        assertThrows(AgentSpecException.class, () -> SkillExpander.check(crm(many)));
        SkillExpander.check(crm(List.of(Map.of("type", "slack"), Map.of("type", "slack"))));
        SkillExpander.check(crm(null));
    }
}
