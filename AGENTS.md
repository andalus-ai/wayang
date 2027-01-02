# Wayang Repository Agent Instructions

These instructions apply to the entire `andalus-ai/wayang` repository. Keep this file short: it is the entry point and routing index, not the repository's knowledge base.

## Java baseline and native interop

- Wayang's supported build/runtime baseline is JDK 25. Keep the root Maven compiler release, CI JDK, release images, generated templates and developer documentation aligned; do not silently lower individual modules to an older baseline.
- Use the finalized Java Foreign Function & Memory (FFM) API for new in-process native interop. Do not introduce JNI or preview FFM without an explicit architecture decision.
- Keep native calls behind narrow, typed Java interfaces. Do not expose raw native addresses or file descriptors to general application code; define explicit arena/session lifetime and close semantics.
- Native interop is not a sandbox boundary. Keep native code minimal, validate all inputs, pin and verify native artifacts, and fail closed when required platform capabilities are unavailable.

## Mandatory workflow

1. Read this file and the applicable focused guidance before changing code.
2. Inspect the owning module, tests, Maven POMs, contracts and existing documentation before editing.
3. Preserve existing class/method structure and public contracts unless a change is explicitly required; explain additions, removals, moves and compatibility impacts.
4. Make the smallest coherent change. Reuse existing abstractions and compatibility seams; do not introduce duplicate modules, APIs, dependency graphs or execution engines.
5. Add or update tests for behavior, compatibility, security and failure paths. Studio shell changes must include real `AppShell` widget coverage at compact, medium and desktop widths; keyboard shortcuts must be tested through the focused shell rather than only through shortcut-policy helpers.
6. Update the authoritative documentation for every changed contract or supported behavior.
7. Report exact verification commands and outcomes. Never describe an unrun build/test as passing or a planned feature as implemented.

## Non-destructive repository changes

- Treat the current repository tree as user-owned working product, not disposable scaffolding. Preserve all existing modules, source files, tests, docs, workflows, generated templates, configuration, and public contracts by default.
- Changes MUST be additive unless the user explicitly approves a specific removal, replacement, migration, or module retirement. A request to refactor, consolidate, modernize, or adopt a new engine is not permission to delete existing functionality.
- Before editing, inspect the current branch and target-branch trees, root build/module declarations, affected module dependencies, and relevant history. Record the baseline paths and the intended scope.
- Before committing and again before opening a PR, inspect the complete diff and changed-file status. Treat every deleted or renamed path as a blocking finding. Do not proceed until each is either restored or explicitly authorized by the user with its exact path and rationale.
- Do not replace a broad existing implementation with a smaller new implementation, reset a directory to a historical snapshot, or restore an old tree wholesale. Integrate historical recovery selectively and preserve all work added since that snapshot.
- For module or package changes, verify that existing root build declarations still resolve, downstream references remain valid, and old implementations remain available until an explicit migration decision and parity evidence exist.
- PR descriptions MUST include a deletion/rename audit. State “no existing paths deleted or renamed” only when the diff confirms it; otherwise enumerate every approved removal and its authorization.
- Never infer that untracked, local-only, ignored, or user-supplied files are disposable because they are absent from Git history. Ask for the source or backup when recovery is required; never fabricate missing content.
- If an unexpected deletion, large unexplained line-count reduction, or missing module is detected, stop the change, restore the affected content from a verified source, and report the issue before continuing.

## Non-negotiable ownership boundaries

- Wayang owns authoring, workflow definitions, composition, validation, compilation, component contracts, packaging, Studio-facing APIs, local runtime integration and its Management Agent.
- Gamelan owns durable workflow execution, scheduling, retries, persistence and run lifecycle.
- Andalus owns agent execution, models, tools, memory and agent lifecycle.
- Agent Builder connector tools use the shared engine-neutral connector/tool contracts. Camel is an optional EIP execution adapter, never a prerequisite for Agent Builder; native and custom non-Camel tools remain first-class. Preserve trusted tenant/project/actor/workflow-run context through nested agent calls; never reconstruct it from model arguments or workflow variables. Carry the exact connector operation version through the provider invocation envelope and reject mismatches at the connector registry boundary. Follow [Agent Builder and Studio guidance](docs/agent-guidance/20-agent-builder-and-studio.md) and [Agent tool interoperability](docs/architecture/AGENT-TOOLS-SKILLS-AND-RELEASE.md).
- Wayang Console remains a separate product/repository: `andalus-ai/wayang-console`.
- Shared, versioned contracts for Wayang and Console belong in `andalus-ai/wayang-core`; Core must not depend on either application.
- Wayang must remain usable without Numou or Wayang Console. Management availability must never be an execution dependency.
- Preserve domain semantics: do not flatten BPMN, DMN, EIP, agent or future specialized models into a lossy generic graph.
- A mode is an authoring experience; a capability pack contributes versioned domain capabilities; a deployment profile determines packaging and operations. Do not conflate them.
- Keep Community, Pro and Enterprise behavior/status aligned with the edition and release documentation. A design service is not a production execution path; generated runtimes must not depend on Studio or Console.

## Focused instructions

Read only the relevant guides for the task, plus any more specific `AGENTS.md` found in the affected subtree.

| Concern | Required guidance |
|---|---|
| Product boundaries, architecture, modes, engines, shared Core | [Architecture and product](docs/agent-guidance/10-architecture-and-product.md), [Multi-mode architecture](docs/MULTI-MODE-ARCHITECTURE.md), [Architecture](docs/ARCHITECTURE.md) |
| Agent Builder, Studio, visual authoring, connectors, skills, Flutter | [Agent Builder and Studio](docs/agent-guidance/20-agent-builder-and-studio.md), [Agent Builder mode](docs/architecture/modes/AGENT-BUILDER.md), [REST connector-tool composition](docs/architecture/REST-AGENT-TOOL-COMPOSITION.md) |
| Publishing, release profiles, package generation and generator hosts | [Publishing and generators](docs/agent-guidance/30-publishing-and-generators.md), [Release](docs/RELEASE.md), [Profiles](docs/PROFILES.md) |
| Error codes, API/frontend mapping, validation and feedback | [Errors and feedback](docs/agent-guidance/40-errors-and-feedback.md), [Error Management](docs/ERROR-MANAGEMENT.md) |
| Plugin trust, isolation, sandboxing, runtime lifecycle and security | [Security and runtime](docs/agent-guidance/50-security-and-runtime.md), [Security](docs/SECURITY.md) |
| Coding conventions, implementation workflow, tests and documentation quality | [Development and quality](docs/agent-guidance/60-development-and-quality.md) |
| Operation-aware connector extension tests | [Operation Connector Test Kit](docs/OPERATION-CONNECTOR-TESTKIT.md) |
| General repository principles and remaining cross-cutting rules | [Repository principles](docs/agent-guidance/00-repository-principles.md) |

## Documentation ownership and maintenance

- Follow [Agent Guidance and Documentation Governance](docs/agent-guidance/GOVERNANCE.md) for document ownership, root/nested instruction boundaries, line budgets, deduplication and review criteria.

- Put detailed, durable rules in the focused guidance file for their concern; put product/technical explanations in the existing canonical docs listed above.
- Do not copy the same rule into multiple documents. Keep one authoritative home and link to it.
- Add a nested `AGENTS.md` only when the subtree meets the criteria in the governance guide; do not create one per module by default.
- Update this index when a guide is added, renamed or retired.
- Keep `docs/ROADMAP.md` as a plan, not proof. Record implementation and verification evidence separately.
- Keep root `README.md` concise and link to focused documentation.

## Status and conflict resolution

Focused guidance supplements this file; it does not override the mandatory ownership boundaries or safety requirements above. If instructions conflict, follow the more restrictive safety rule and raise the conflict rather than silently choosing an interpretation. Mark target architecture and planned behavior as proposed/planned until implementation and verification establish otherwise.

## Integration and connector guidance

- Follow [Integration and connector guidance](docs/agent-guidance/55-integration-and-connectors.md) for Apache Camel, Integration IR, EIP compatibility, governed egress, and HTTP transport rules.
- Keep canonical technical contracts in the linked architecture documents; the focused guide contains contributor constraints.
