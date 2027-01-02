# Development And Quality

> Extracted from the former root `AGENTS.md`. These are repository agent instructions; update the relevant section here rather than growing the root index.

## Product and ownership boundaries

- Wayang owns workflow definitions, composition, validation, compilation, component contracts, packaging, Studio-facing APIs, local runtime integration, and its Management Agent.
- Gamelan owns durable workflow execution, scheduling, retries, persistence, and run lifecycle. Do not implement a competing durable workflow engine in Wayang.
- Andalus owns agent execution, models, tools, memory, and agent lifecycle. Integrate through adapters and stable contracts.
- Wayang Console is a separate product/repository: `andalus-ai/wayang-console`. Do not fold its central control-plane server or fleet-management UI into this repository.
- Numou (`andalus-ai/numu`) remains an independent platform. Use optional, versioned adapters only for capabilities with verified contracts. Wayang must remain usable without Numou.

## Editions and runtime deployment topologies

Wayang is one multi-mode Studio product with two runtime operating topologies from one codebase (`docs/EDITIONS.md` is the reference). Do not confuse Studio product modes (Agent Builder, Integration / ESB, Business Automation, Intelligent Business Automation, future Creative Content) with `WAYANG_MODE=community|design`, which controls server operating behavior.

- **Community / development (all-in-one):** Studio, design server and execution in one runtime, with no required external service.
- **Pro / Enterprise (separated):** a design-time Studio for production that never serves production traffic; **generated runtimes** as standalone services (agent runtime, or workflow runtime from BPMN, DMN, EIP or common workflows; targets in `docs/RELEASE.md`); and **Wayang Console** (separate repository) to manage all services.

Rules for contributors: a definition means the same across Studio product modes and both runtime topologies; a generated runtime never depends on Studio or the Console to execute and carries only what its workflows use; the all-in-one mode stays usable with no external service; the design service is never a production execution path in the separated mode; do not put workflow semantics in the Console or fleet management in this repository. `WAYANG_MODE=design` (design-only server) exists; mark anything not yet built (the all-in-one distribution, an agent-runtime generator, edition entitlements) as proposed, as `docs/EDITIONS.md` does.

## Implementation workflow

1. Inspect the relevant module, tests, Maven POMs, and existing documentation before editing.
2. Reuse existing abstractions and compatibility seams. Avoid duplicate modules or parallel APIs.
3. Make the smallest coherent change that advances an agreed roadmap phase.
4. Add or update tests for behavior, compatibility, security, and failure paths.
5. Update relevant docs when contracts, supported behavior, or verification status changes.
6. Do not silently change public contracts, serialized formats, plugin IDs, component IDs, or workflow semantics. Document migration/compatibility when changes are necessary.
7. Do not add dependencies or new Maven modules without explaining why existing dependencies/modules are insufficient.
8. Do not mark a roadmap item complete merely because a type, stub, or interface exists.

## Verification and honesty

- Run the narrowest relevant tests first, then the full Maven verification when the environment permits.
- Record exact commands and outcomes. Distinguish source inspection, compilation, unit tests, contract tests, integration tests against fakes, tests against real services, and production verification.
- If JDK, Maven, Quarkus code generation, external artifacts, services, or Flutter tooling are unavailable, state that limitation; do not imply the build or test passed.
- Preserve the detailed verification caveats in `docs/ARCHITECTURE.md` and related module docs.
- Treat `docs/ROADMAP.md` as a plan. Update status only with evidence from implementation and tests.

## Java and module conventions

- Wayang's minimum supported JDK and Maven compiler release are Java 25. Use JDK 25 for local builds, CI, generated applications and runtime images; do not add Java 21 compatibility profiles or lower module-specific release overrides. Any future baseline change requires an explicit platform decision and coordinated updates to build, CI, generated artifacts and support documentation.
- Prefer Java records for immutable data where consistent with the current baseline. Avoid Lombok unless the existing module already requires it.
- Keep core modules free of transport, Quarkus, persistence, and vendor-specific dependencies unless their responsibility explicitly requires them.
- Use SPIs/adapters for persistence, transports, identity, secrets, and external engines.
- Validate inputs at trust boundaries; bound payload sizes, recursion, expression evaluation, and resource usage.
- Never log secret values, access tokens, raw credentials, or sensitive workflow payloads.

## Documentation

- Mark planned behavior as proposed/planned and implemented behavior as implemented, with verification status.
- Keep examples consistent with actual supported schemas and APIs. Label illustrative manifests and pseudocode as examples.
- When changing a public contract, update its documentation and compatibility/conformance fixtures.
- Keep `docs/guide/` (architecture, sequences, features, developer guide; Mermaid diagrams) in step with the code: a change to node types, execution flow, extension points or release behavior updates the matching guide page.
- Keep root README concise and link to focused documents such as `docs/ROADMAP.md`, `docs/ARCHITECTURE.md`, and `docs/PROFILES.md`.


## Operation connector extension conformance

- Use the published `wayang-operation-testkit` artifact for JUnit 5 conformance assertions; add it with Maven `test` scope only. Do not add it to production/runtime dependency graphs.
- Every advertised operation id/version must be exercised through `callOperation` using concrete valid inputs and an observable request probe. Deliberately set a conflicting legacy selector in mutable config to prove dispatch is pinned by the supplied id/version.
- Assert exact descriptor/executable parity, expected transport method and route, request-count delta, and rejection of unsupported ids/versions before I/O. Use the explicit request-count overload for operations that make multiple requests.
- Preserve separate tests for operation payload semantics, OAuth scopes/access/side-effect/idempotency metadata, and legacy `call(config, inputs)` behavior where supported. The shared kit deliberately does not guess connector-specific metadata or payload correctness.
- See [Operation Connector Test Kit](../OPERATION-CONNECTOR-TESTKIT.md) for artifact coordinates and a complete usage example.

## PR discipline
- Use a dedicated feature branch and open a PR against the default branch for each coherent milestone.
- PR description states scope, ownership, security implications, tests actually run, and known gaps.
- Do not merge unless explicitly requested.
