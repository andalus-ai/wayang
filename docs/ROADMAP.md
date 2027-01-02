# Wayang Roadmap

This is the navigation index for the Wayang product roadmap. Detailed roadmap content is organized by **concern**, not kept in one chronological mega-document.

The modularization is documentation-only: it does not change implementation scope, architecture decisions, task status, or code. Existing checklist markers, dates, caveats, and verification claims were carried into the concern documents.

## Product and architecture

- [Architecture and product direction](roadmap/ARCHITECTURE-AND-PRODUCT.md) — product planes, architectural principles, component/plugin model, repository boundaries, phased roadmap, and platform direction.

## Engineering workstreams

- [Runtime and security](roadmap/RUNTIME-AND-SECURITY.md) — execution lifecycle, deployment, generator host, isolation, FFM, and runtime modularization.
- [Integrations and EIP](roadmap/INTEGRATIONS-AND-EIP.md) — Apache Camel, Integration IR, engine-neutral connector SPI, protocols, transport security, and EIP compatibility.
- [Studio and Agent Builder](roadmap/STUDIO-AND-AGENT-BUILDER.md) — Studio authoring/onboarding, Agent Builder, agent lifecycle/delegation, and error management.
- [Publishing and releases](roadmap/PUBLISHING-AND-RELEASES.md) — dependency minimization, generated packages, Agent Package lifecycle, artifact integrity, signing, provenance, and release operations.
- [Quality and operations](roadmap/QUALITY-AND-OPERATIONS.md) — verification policy, acceptance criteria, cross-cutting quality, testing, and operational resilience.

## Roadmap maintenance rules

1. Each concern document owns its detailed roadmap items. Keep this file as an index and concise cross-workstream overview.
2. Do not duplicate a task across concern files. Link to the owning item when another workstream depends on it.
3. Preserve status semantics: `[x]` means the source roadmap marked the item complete; it does not independently prove CI or production readiness.
4. Keep implementation-authored, test-authored, CI-verified, integration-verified, and production-verified states distinct. Never upgrade a status without evidence.
5. Record cross-workstream dependencies explicitly in the owning concern document.
6. Add new dated implementation notes to the appropriate concern document rather than appending them to this index.
7. Update related architecture/ADR/specification documents when a roadmap change alters a decision; the roadmap must not silently supersede those sources of truth.

## Status interpretation

- **Completed (`[x]`)**: marked complete in the source roadmap; retain any qualification that says tests or CI are pending.
- **Open (`[ ]`)**: not completed in the source roadmap.
- **Verification pending**: implementation or tests may be authored, but no successful verification is claimed.
- **Proposed / staged**: direction or contract exists, but implementation is not necessarily enabled.

## Extraction integrity

The six concern documents partition the prior roadmap sections. No implementation source files, modules, or existing documentation were deleted or moved as part of this documentation reorganization. The original detailed sections are retained in their new concern files.

### Runtime source dependency inventory — 2027-01-02

**Status: key source-level coupling points inspected; complete automated import scan and Maven verification remain open.**

- [x] Confirm `DomainHandler`, `NodeRunner`, `ReferenceEngine`, `DomainHandlerExecutorAdapter` and `Profile` are coupled to BPMN `PlanNode`/`ExecutionPlan` contracts.
- [x] Identify co-located domain handlers: `DmnHandler`, `EipHandler`, `AgentHandler`, and `HumanHandler`; record their direct imports and candidate ownership.
- [x] Identify the existing definition-extractor discovery test's expectation of process, decision, agent, integration-pipeline and skill providers on the composed runtime classpath.
- [x] Document why runtime profiles filter execution behavior but do not prune Maven dependencies in [Runtime source dependency inventory](architecture/runtime-source-dependency-inventory.md).
- [ ] Define and review a domain-neutral invocation/result contract before extracting handler implementations.
- [ ] Add the BPMN compatibility adapter and retain the current public BPMN execution APIs.
- [ ] Extract DMN, Agent, EIP and Human adapters additively with compatibility facades where required.
- [ ] Split definition-extractor implementations and verify optional provider discovery on isolated classpaths.
- [ ] Add source-wide import/architecture tests and actual Maven dependency-tree/package-content fixtures.

**Architectural correction:** the first extraction is a neutral component invocation core plus a BPMN adapter; current `wayang-runtime` cannot become BPMN-independent by merely moving its POM dependencies. No runtime source or dependency was changed in this audit.

## Agent Builder engine-neutral runtime interoperability — 2027-01-02

**Status: SPI and REST connector provider bridge merged; real model-loop dispatch integration remains open.**

- [x] Merge the engine-neutral agent-tool provider/registry contracts and REST connector-backed provider bridge (PR #1816).
- [x] Document the non-Camel interoperability requirement in root and focused Agent Builder contributor instructions.
- [x] Clarify that the existing `LlmAgentInvoker` compatibility path and the newer SPI provider are not yet a single end-to-end production execution path.
- [ ] Add a single dispatch adapter at the existing `AgentInvoker` tool-call boundary; do not add a second LLM loop or duplicate authorization.
- [ ] Construct SPI invocation context only from trusted run registry data; model arguments remain payload-only.
- [ ] Preserve the existing legacy connector path until native and SPI-backed tool parity is proven.
- [ ] Add end-to-end model-loop tests for non-Camel connector providers, native tools, approval replay, tenant/project isolation, deadlines, cancellation, cleanup and output redaction/bounds.
- [ ] Expose the same version-pinned tool catalog to Studio and enforce exact operation/connection locks during publication.
- [ ] Verify release dependency closure includes only selected connector provider and runtime artifacts, without pulling Camel unless the selected provider requires it.
