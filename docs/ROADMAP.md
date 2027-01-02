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

## Latest implementation updates

- [Runtime component execution metadata](architecture/runtime-component-execution-metadata.md) — reserved tenant/environment/correlation/idempotency context passed to selected component executors; focused tests authored, CI pending.
- [Runtime source dependency inventory](roadmap/RUNTIME-AND-SECURITY.md#runtime-source-dependency-inventory--2027-01-02) — source-level domain coupling findings and the additive extraction sequence.
- [Numeric JSON body routing](roadmap/INTEGRATIONS-AND-EIP.md#numeric-json-body-routing--2027-01-02) — schema-v7 exact numeric comparisons and inclusive ranges for Camel CBR; CI verification pending.
- [Agent Builder connector interoperability](roadmap/INTEGRATIONS-AND-EIP.md#agent-builder-interoperability-over-the-integration-spi--2027-01-02) — engine-neutral tool-provider bridge and remaining model-loop integration.
- [REST Agent Builder connector-tool composition](architecture/REST-AGENT-TOOL-COMPOSITION.md) — explicit host-owned composition factory, strict connector mapping and fail-closed service requirements; application lifecycle wiring remains open.
- [Studio shell modularization](roadmap/STUDIO-AND-AGENT-BUILDER.md#studio-shell-modularization-and-provisioning-model-correction--2027-01-02) — modular shell extraction and provisioning constructor correction.
- [Trusted runtime-provider release resolution](roadmap/PUBLISHING-AND-RELEASES.md#trusted-runtime-provider-release-resolution--2027-01-02) — design-selected provider artifacts carried into generated release roots.


## Agent Builder SPI dispatch in the reference model loop — 2027-01-02

**Status: reference dispatch adapter implemented; host composition and end-to-end conformance remain open.**

- [x] Add an optional engine-neutral `AgentToolRegistry` dispatch seam to the existing `LlmAgentInvoker`; keep one model loop.
- [x] Route only explicitly bound tools with an exact installed descriptor match through the SPI; retain the legacy connector path for unmatched bindings.
- [x] Ensure SPI dispatch performs one authorization through the registry and does not repeat legacy authorization.
- [x] Propagate trusted workflow run identity from `AgentHandler` and preserve tenant/project/actor/run context through nested `SubAgents`.
- [x] Bound SPI result bytes and model-facing characters; preserve untrusted-result handling and best-effort cancellation on deadline/interruption.
- [x] Add an explicit REST composition factory that assembles the connector-backed registry from host-supplied authorization, mapping, schema and secret-reference services.
- [ ] Wire that factory into the actual REST application run lifecycle and prove the configured registry reaches every supported agent runtime.
- [ ] Add full server-level tests for approval receipts, replay, cross-project/tenant denial, cancellation propagation, connector cleanup, redaction and provider failures.
- [ ] Expose version-pinned descriptors to Studio and validate the same provider closure during publish.
- [ ] Prove generated dependency closure includes only selected provider artifacts and does not pull Camel unless the selected connector requires it.


## Connector operation version pinning — 2027-01-02

**Status: version is carried and checked through the engine-neutral connector invocation envelope.**

- [x] Add an operation version to `ConnectorOperationDescriptor` and `ConnectorInvocation`.
- [x] Reject operation ID/version mismatches in the tenant-bound connector registry wrapper.
- [x] Require the REST Agent Builder provider catalog to match host operation version, idempotency and mutation metadata to the installed connector descriptor.
- [ ] Migrate each installed connector provider to declare explicit operation versions and add contract tests for upgrades/compatibility.
