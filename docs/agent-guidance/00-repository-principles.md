# Repository Principles

> Extracted from the former root `AGENTS.md`. These are repository agent instructions; update the relevant section here rather than growing the root index.

# Repository Agent Instructions

These instructions apply to the entire `andalus-ai/wayang` repository. Follow them in addition to any more specific `AGENTS.md` files in subdirectories.

## Java capability ecosystem and Aljabr integration

Before adding numerical, statistical, scientific-computing, tensor, ML, NLP or model-computation capabilities, read [Java Capability Ecosystem and Aljabr Integration](docs/architecture/JAVA-CAPABILITY-ECOSYSTEM-AND-ALJABR-INTEGRATION.md).

- Aljabr is the canonical reusable Java computational framework; do not duplicate its algorithms in Wayang. Use thin, typed Wayang adapters over Aljabr-owned public APIs.
- Wayang owns workflow-facing operators/components, external-system connectors, schemas, authoring contributions, composition and release dependency resolution. Aljabr does not become Wayang's database, vector-store, messaging or SaaS connector framework.
- Preserve ecosystem ownership: AQLI owns inference serving; Tafkir owns training/adaptation workflow orchestration; Andalus owns agent runtime; Gamelan owns durable workflow execution. Integrate through their existing adapters/contracts.
- Do not infer implementation maturity from a module, model-family project, parser, provider descriptor or roadmap entry. Check Aljabr's current capability inventory, exact public API, build profile, tests and published artifact before depending on it.
- Aljabr currently documents JDK 25 while Wayang's root Maven build targets Java 21. Do not add a direct Aljabr dependency or silently raise Wayang's baseline until bytecode, dependency, Quarkus and runtime compatibility are verified. Use a versioned isolated worker only when a real use case justifies it.
- Keep Aljabr and third-party computational artifacts optional and narrowly scoped. Never pull all models, GPU/native backends, AQLI serving or Tafkir training into a basic Wayang runtime.
- Distinguish capability contracts, contribution kinds, implementation providers, extension packages, composite packs and Studio modes. Extend the existing extension SPI/manifest additively; do not create a parallel plugin framework.
- For every new adapter, document input/output types, numerical semantics, provider requirements, lifecycle/cancellation, resource limits, compatibility, dependency closure and maturity evidence.

## Worker payload and output authorization (WPF-004E5)

- Keep the frame codec opaque and decode payloads only through the versioned typed payload codec. Reject unsupported payload versions, malformed UTF-8/Unicode, empty or oversized fields, truncated fields and trailing bytes.
- The worker HELLO provider ID and provider API version are claims, not authority. Compare them against the already verified package manifest and host-selected provider identity before accepting the handshake; never let HELLO select a package or provider.
- Resolve OUTPUT_BEGIN using an immutable host-created AuthorizedOutputCatalog derived from the deterministic plan. Require exact relative path and artifact-kind equality. Never trust worker ownership, reconciliation, digest or output size declarations.
- Reject case-folded output path collisions when constructing the catalog, even if the planner should already have caught them; the host boundary is independently defensive.
- Do not pass worker-controlled paths directly to staging. Resolve the declaration first, then pass the original planner-owned PlannedOutput to BoundedOutputTransferReceiver.
- DIAGNOSTIC and FAILURE messages are untrusted content. Apply bounded streaming, redaction and safe structured logging before surfacing them. The current codec does not itself sanitize text.
- Payload v1 is an explicit binary contract, not JSON. Add fields only under a deliberately versioned schema change; v1 must reject trailing bytes.
- PLAN/GENERATE/VALIDATE/CANCEL host-to-worker payload contracts and a session coordinator remain separate work. Do not claim a complete executable protocol or enable provider execution.

## Immutable agent definition recovery

- Wayang owns the authoring, publication, tenant scoping, retention and revocation policy for Wayang-authored agent definitions. Andalus Runtime consumes a host-resolved immutable revision; do not create a competing Runtime definition repository.
- During recovery, resolve the exact `(tenantId, DefinitionKind.AGENT, definitionId, publishedVersion)` coordinate with `DefinitionStore.getVersion`. Never use `getLatest`, a mutable draft revision, a generated ResourceId, or a display version as a recovery fallback.
- Bind the host namespace, tenant, kind, ID, published version, canonical document SHA-256 and mapper compatibility version into the continuation identity. Canonicalize JSON deterministically; never hash `Map.toString()` or depend on insertion order.
- A stored tenant ID is not authorization. Re-check current tenant access, execution permissions and revocation policy before model/tool execution. Missing, revoked, incompatible or digest-mismatched revisions fail closed.
- Keep provider/model configuration and tool implementation/schema revision pinning separate from agent-definition history. A definition-only resolver does not make durable continuation safe or complete.
- Update [Agent definition revision resolution](docs/architecture/AGENT-DEFINITION-REVISION-RESOLUTION.md) and the roadmap whenever this contract or its verification status changes.
