# Studio: agent and skill forms

The **Agents** and **Skills** screens have a **Form** view next to the JSON view (the toggle at the top of the editor). The JSON document stays the source of truth:
every form edit rewrites it, keys the form does not know are kept, and a change made in the JSON view or by opening another definition refills the form.
Nothing is sent anywhere until you use Save draft, Validate or Publish, and the server's validation is authoritative.

Modes, the template gallery and using a saved agent from a process are in [STUDIO-MODES](STUDIO-MODES.md).
The concept (connectors as tools, skills, release packaging, what is still planned) is in
[AGENT-TOOLS-SKILLS-AND-RELEASE](architecture/AGENT-TOOLS-SKILLS-AND-RELEASE.md).

## Agent form

| Section | Edits | Notes |
|---|---|---|
| Basics | `model`, `name`, `maxSteps` (1-50), `timeoutSeconds` (1-3600) | numbers are clamped; blank removes the key and the server default applies |
| Persona | `options.persona`: role, tone, reply language, boundaries | blank persona removes the option; other `options` (e.g. `memory`) are untouched |
| Instructions | `systemPrompt`, `inputTemplate` | the preview shows what the model is told: persona block, then the prompt with `{{ }}` still unfilled |
| Guardrails | `options.guardrails`: redact email/phone/card, max output characters, blocked terms | enforced by Wayang on the agent's returned text; see `docs/RELEASE.md` (best-effort redaction, no prompt or tool filtering) |
| Skills | `skills`: ids of published skills, one per line | published skills are offered as one-tap suggestions; the server resolves them on validate and run |
| Tools | name, connector `type`, description, `config` (JSON), "needs human approval" | `requireApproval` is kept equal to the tools that need approval, so renaming or removing a tool cannot leave a dangling name |

## Skill form

Name, **instructions** (plain text or Markdown, with a character count against the 20,000 limit and a preview of how the skill is appended to the agent's
prompt) and **tools**. Hints mirror the server (`SkillExpander.check`): instructions are required, tool names must be unique.

## Adding tools (both forms)

- **Add tool**: a blank tool.
- **From catalog**: every connector type the server has registered (`GET /api/v1/catalog/tools`), grouped by category and labelled with the extension that
  contributed it. A type with a template adds a ready-made tool (credentials as `${secret:NAME}`, tools with outward side effects start with "needs human
  approval", allow-lists are placeholders to replace); any other type adds a blank tool of that type. An older server without the catalog falls back to the
  types this Studio knows.
- **Reuse existing tool**: copies a tool that another agent or skill already defines (renamed when the name clashes).
- **Call another agent**: tool type `agent`. The tool's settings card has a dropdown of the saved agents (from every project, "Name · Project"); the callee is stored by id in `config.agent`. Hints mirror the server checks: a callee is required and must look like an id (letters, digits, `_`, `.`, `-`, at most 100). The cycle, missing-callee and approval-gated-callee checks run on the server when you validate or publish, and the message names the agents involved. See [AGENT-AS-TOOL](architecture/AGENT-AS-TOOL.md).
- The connector type field autocompletes from the catalog; any other type name is still accepted and checked by the server.

An extension's connectors appear here without a Studio release; the extension describes them with `WayangExtension.toolTypes()`
(see the developer guide, "Recipe: add a connector").

Tool hints (missing name/type, literal credentials, malformed `${...}`) mirror the publish checks (`AgentToolCheck`) so they show up while typing;
a tool's `config` is written back only while it is a valid JSON object. Credentials go in as `${secret:NAME}` references, never literals.

Not in the forms yet: the memory option, `outputKeys`, connected-account operation discovery (the catalog lists connector types, not what a connection
may do), and running a test against the agent.

Verification: the pure helpers (`studio/lib/data/agent_form.dart`) and the form widget have unit and widget tests (`studio/test/agent_form_test.dart`,
`studio/test/skill_builder_test.dart`) that run in CI with `flutter analyze`. The forms have not been looked at in a running app.
