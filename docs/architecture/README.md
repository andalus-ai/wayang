# Wayang Architecture Documentation Map

> Purpose: navigation and source-of-truth ownership. This index consolidates the architecture documentation; it is not a second architecture specification. The linked documents remain authoritative only for the concerns assigned below. Where documents overlap, follow the authority order in this index and update the existing owner document rather than creating another parallel design.

## 1. Architecture authority map

| Concern | Authoritative document | Scope |
|---|---|---|
| Product shape, Studio modes and domain ownership | [Multi-Mode Platform Architecture](../MULTI-MODE-ARCHITECTURE.md) | One Wayang product, modes, domain semantics, platform layers and ownership boundaries |
| Studio design-time to generated application lifecycle | [Studio Authoring to Generated Applications](STUDIO-AUTHORING-TO-GENERATED-APPLICATIONS.md) | Full Studio authoring environment, portable source project, publish/compile boundary, runtime independence and target deployment choices |
| Generator providers and template packs | [Generator Provider and Template Architecture](GENERATOR-PROVIDER-AND-TEMPLATE-ARCHITECTURE.md) | Provider SPI, template separation, multi-provider planning, staging, reproducibility, trust and generated-source independence |
| Generator provider implementation audit | [Generator Provider Existing-Seam Audit](GENERATOR-PROVIDER-SEAM-AUDIT.md) | Actual publish, runtime extension, Core plugin and lock contracts; reuse decisions and remaining generator-specific gaps |
| Generator provider manifest | [GeneratorProvider Manifest Contract](GENERATOR-PROVIDER-MANIFEST-CONTRACT.md) | Proposed Wayang-specific manifest envelope, compatibility, dependencies, outputs, permissions, resource bounds and conformance fixtures |
| Generator provider Java SPI | [Generator Provider Java SPI](GENERATOR-PROVIDER-JAVA-SPI.md) | Initial Java provider lifecycle API, immutable model/request contracts, staging capabilities and host-enforced conformance rules |
| Generator provider planner and source lock | [Deterministic Generator Planning](GENERATOR-PLANNER.md) | Pure deterministic provider/artifact/template dependency ordering, output-policy enforcement and portable source-generation lock contract |
| Plugin, contribution and package composition | [Extension Platform and Marketplace](EXTENSION-PLATFORM-AND-MARKETPLACE.md) | Plugin identity, discovery, trust, activation, marketplace and lifecycle |
| Atomic/composite composition and production release topology | [Composable Plugins and Production Release Architecture](COMPOSABLE-PLUGINS-AND-RELEASE-TOPOLOGIES.md) | Atomic and composite plugins, contribution/artifact shapes, dependency closure, monolith/services/workers and future cloud-native deployment |
| Flutter Studio contribution model | [Studio Capability Manifest](STUDIO-CAPABILITY-MANIFEST.md) | Studio realms, palettes, editors, inspectors, declarative and compiled UI contributions |
| Flutter Studio application structure and code placement | [Studio architecture guide](../../UI/studio/ARCHITECTURE.md) | Host bootstrap, composition roots, capability adapter ownership, dependency direction and incremental refactoring rules |
| DMN editor host boundary | [DMN Plugin Repository Boundary](DMN-PLUGIN-BOUNDARY.md) | Plugin-owned DMN persistence contract and Studio host adapter migration |
| Current release behavior and user-facing release contract | [From Design to Release](../RELEASE.md) | Implemented release targets, API, generated artifacts, commands, secrets and verification caveats |
| Current extension-to-release implementation gaps | [Extension and Release Contract Audit](EXTENSION-RELEASE-CONTRACT-AUDIT.md) | Source-backed inventory of existing registries, locks, publisher integration gaps and migration constraints |
| Current artifact resolver implementation | [Release Artifact Resolution](release-artifact-resolution.md) | Existing component-to-artifact mapping, artifact lock and generated POM/SBOM verification |
| Current trusted release provenance resolution | [Release Provenance Resolution](RELEASE-PROVENANCE-RESOLUTION.md) | Server-side definition/node/pack/engine resolution and attribution into existing component/artifact locks |
| End-to-end implementation gaps | [Studio-to-Release Implementation Audit](STUDIO-TO-RELEASE-IMPLEMENTATION-AUDIT.md) | Source-backed trace of Flutter contributions, Java contracts, runtime registries and publisher/artifact locks |
| Agent tools, skills and generated agent runtime | [Agent Tools, Skills and Release](AGENT-TOOLS-SKILLS-AND-RELEASE.md) | Agent-specific contribution discovery, tool/skill binding and release behavior |
| Agents calling agents; agents on the server's reference engine | [Agent as tool](AGENT-AS-TOOL.md), [Server agent runtime (design)](SERVER-AGENT-RUNTIME.md) | Sub-agent contract and limits; the proposed per-run `AgentRuntime` port and `wayang.agents=llm` |
| Runtime management protocol and adapters | [Runtime management client](runtime-management-client.md) and [runtime management host](runtime-management-host.md) | Runtime registration/management contracts and their implementation boundaries |

| Cross-cutting architecture implementation snapshot | [Architecture implementation snapshot](../ARCHITECTURE.md) | Historical/cross-cutting implementation notes and verification evidence; subordinate to current concern-specific architecture documents and code |
| Architecture ownership and navigation | [This architecture map](README.md) | Canonical architecture-document ownership, required reading and module boundaries |
| Architecture decision records | [ADR index and authoring rules](../decisions/README.md) | Canonical index for decisions in both ADR directories; decision status and implementation verification are tracked separately |

## 2. Required reading by change type

- **Studio UX, modes, low-code authoring, domain editors:** read Multi-Mode Platform Architecture, Studio Authoring to Generated Applications, and Studio Capability Manifest.
- **Source projects, publish/compile, release artifacts or deployment targets:** read Studio Authoring to Generated Applications and From Design to Release. For dependency changes, also read Extension and Release Contract Audit and Release Artifact Resolution.
- **Code generation, generator providers or templates:** read Generator Provider and Template Architecture plus Studio Authoring to Generated Applications; reuse the existing publish, extension, lock and reconciliation seams. Read Generator Provider Existing-Seam Audit, GeneratorProvider Manifest Contract and Generator Provider Java SPI before adding or changing a manifest, registry, SPI or lock.
- **Plugins, connectors, atomic/composite reuse, package dependencies or marketplace:** read Extension Platform and Marketplace, Composable Plugins and Production Release Architecture, and the implementation audit.
- **Flutter contribution loading:** read Studio Capability Manifest and Composable Plugins and Production Release Architecture.
- **DMN editor persistence or host integration:** read DMN Plugin Repository Boundary and Business Automation Mode Architecture.
- **Agent tools, skills or Andalus integration:** read Agent Tools, Skills and Release plus the ownership guidance in Multi-Mode Platform Architecture.
- **Runtime registration or Console integration:** read the runtime-management contracts and the Studio-to-generated-application lifecycle.
- **Cross-layer contribution mapping or end-to-end release changes:** read Studio-to-Release Implementation Audit and Release Provenance Resolution before changing any registry, provider SPI, node catalog or publisher dependency selection.

## 3. Existing module ownership — extend before adding

The repository is already modular. New work should first be placed in the existing owner below; a new Maven module, registry, compiler, resolver, manifest, lockfile or runtime is justified only when a concrete responsibility cannot be implemented cleanly within these boundaries.

| Existing module / area | Owns | Must not become |
|---|---|---|
| wayang-api-core | Wayang application-facing API abstractions and contracts used by this repository | A duplicate of shared Wayang/Console contracts intended for andalus-ai/wayang-core |
| wayang-agent, wayang-business-process, wayang-dmn, wayang-integration | Domain definitions, domain validation and compilation semantics | A universal lossy graph model or a second execution engine |
| wayang-expression, wayang-cel | Expression language and evaluation integration | Per-domain duplicate expression evaluators |
| wayang-runtime | Wayang component execution, handlers and runtime-neutral invocation seams | Durable workflow scheduling/retry/run lifecycle owned by Gamelan |
| wayang-adapter-andalus, wayang-adapter-gamelan | Adapters to Andalus agent execution and Gamelan durable workflow execution | Copies of Andalus or Gamelan internals |
| wayang-gamelan-worker | Generated Gamelan worker/runtime assembly | A second workflow engine |
| wayang-connectors, wayang-endpoints-*, wayang-store-jdbc, other connector modules | External systems, protocols, endpoint and storage integration | A general computational framework or duplicate clients hidden in composites |
| wayang-publish | Workspace analysis, component/artifact resolution, generated application assembly and release provenance | A second plugin registry or independent dependency-resolution model |
| wayang-deployment, wayang-deployment-quarkus | Deployment abstractions and Quarkus-specific deployment integration | Workflow/domain semantics or mandatory deployment infrastructure in core |
| wayang-embed | Embedded standalone runtime assembly | The full Studio distribution or every feature module by default |
| wayang-management-client | Runtime-side management protocol client | Console server, fleet database or a runtime execution dependency |
| studio/ | Flutter low-code authoring experience and mode-specific editors | Backend business rules, duplicate validation/compiler logic or production runtime |
| wayang-core repository (when published and verified) | Shared versioned contracts intentionally consumed by Wayang and Wayang Console | Wayang application services, Quarkus bootstrap or execution implementations |

The table is an ownership guide, not a declaration that every target feature is implemented. Verify the actual module API and tests before extending it. The root Maven reactor and module POMs remain the source for current build membership.

## 4. One lifecycle, distinct artifacts

Keep the authoring and production paths connected by immutable contracts, not by sharing the entire Studio runtime:

~~~mermaid
flowchart LR
  subgraph Design["Design time — Studio"]
    Modes["Modes and domain-native editors"]
    Catalog["Schemas, palettes, connectors, components and validators"]
    Preview["Preview, test, debug and validate"]
    Source["Versioned source project"]
    Modes --> Catalog --> Preview --> Source
  end
  subgraph Compile["Publish and compile"]
    Analyze["Analyze immutable published definitions"]
    Resolve["Resolve selected contribution and dependency closure"]
    Lock["Lock exact versions, digests and artifact graph"]
    Build["Generate and verify target artifacts"]
    Analyze --> Resolve --> Lock --> Build
  end
  subgraph Production["Production — independent of Studio"]
    App["Standalone / modular monolith"]
    Services["Explicit services and workers"]
    Ops["Optional Console / deployment management"]
    App --- Ops
    Services --- Ops
  end
  Source --> Analyze
  Build --> App
  Build --> Services
~~~

### Design-time guarantees

- Studio provides the complete **supported** authoring catalog for enabled realms: domain-native designers, schemas, validators, inspectors, connector/component discovery, templates, preview/test/debug and release planning.
- Low-code is the primary authoring experience, not a limitation on extensibility. Advanced users and developers can add typed custom components, scripts or external workers through explicit versioned contracts and policy.
- Shared editor infrastructure is reusable, but BPMN, DMN, EIP, agent and future data/content/media definitions retain their own semantics.
- Studio may be distributed as an integrated monolith. Its design-time dependencies are not production runtime dependencies.

### Publish/release guarantees

- Compile immutable published versions, not mutable drafts.
- Resolve only the selected design's contribution roots and explicit profile features.
- Reuse the existing package, component and artifact resolution seams; preserve dependency attribution across their locks.
- Separate authoring, compile-time, runtime, worker and deployment-only artifacts.
- Generate a reproducible, immutable application with exact dependency versions/digests, configuration schema, opaque secret references, provenance and target requirements.
- Generated applications run without Studio, marketplace access or Console availability.
- A monolith is a valid target but must contain only the selected runtime closure. Multi-service output requires explicit boundaries and verified service contracts; it is not inferred from a single HTTP service.

## 5. Consolidation rules

1. **One owner per responsibility.** Extend the existing module/document that owns the concern; do not add parallel abstractions for the same lifecycle.
2. **One source of truth per contract.** Before adding a DTO, manifest, schema, registry, resolver or lock, check the existing Wayang modules and andalus-ai/wayang-core.
3. **Keep layers distinct.** Mode (authoring experience), capability pack (available domain contributions), plugin (package lifecycle), component (executable capability), node (workflow representation), provider (implementation), artifact (immutable bytes) and deployment profile (operating topology) are not interchangeable.
4. **Keep design-time and runtime dependency graphs separate.** UI editors, palettes, preview tools and marketplace clients must not leak into generated applications.
5. **No speculative implementation claims.** Mark future modes, providers, service decomposition, dynamic installation and Kubernetes/operator support as planned until implemented and verified.
6. **No documentation forks.** Add only unique material to the authoritative document. If a new document becomes authoritative for an existing concern, migrate and redirect the old material in the same change.
7. **No module proliferation by default.** A new Maven module requires a demonstrated dependency/lifecycle boundary, a concrete consumer, a clear owner and tests proving it can be independently built or assembled.
8. **Preserve verification evidence.** Distinguish source inspection, compilation, unit/contract/integration tests and real deployment verification.

## 7. Architecture decision records

Use the [ADR index and authoring rules](../decisions/README.md) before creating or updating a decision. Existing ADRs remain in their current directories; the index is the single navigation entry point. A decision's Accepted status records the decision, not implementation completion or production readiness. Keep implementation progress and verification evidence in the owning architecture specification and workstream roadmap.

## 8. Relationship to narrower or historical documents

[Atomic Extensions and Release Profiles](ATOMIC-EXTENSIONS-AND-RELEASE-PROFILES.md) contains useful atomic/composite examples and release-profile details. Its concepts are incorporated into the broader Composable Plugins and Production Release Architecture. Treat the broader document as the current cross-cutting authority; keep the atomic document as supporting detail and avoid introducing conflicting definitions or duplicating future additions.

[Foundation Contract Audit](FOUNDATION-CONTRACT-AUDIT.md) and [Extension and Release Contract Audit](EXTENSION-RELEASE-CONTRACT-AUDIT.md) are implementation audits, not competing target architectures. Their findings are time-bound and must be refreshed when the corresponding code changes.
