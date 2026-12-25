# M1 — Foundation Contract Audit

> Status: **living foundation audit**. Baseline observations were made on 2026-11-24; implementation status below is updated as M1 work lands. Proposed target contracts remain explicitly distinguished from implemented code.

## 1. Purpose

Wayang is one low-code product with multiple authoring experiences:

- Agent Builder
- Integration / ESB
- Business Automation (BPMN / DMN)
- Intelligent Business Automation (cross-domain composition)
- Creative Content (future)

The modes must reuse a neutral project, document, schema, component, artifact and deployment foundation without forcing all domains into one graph language or execution engine.

Keep three independent concepts separate:

1. **Studio product mode** — which designer and domain tools the user is working with.
2. **Server operating mode** — `WAYANG_MODE=community|design`; whether the design server may execute.
3. **Runtime deployment topology** — Community all-in-one; Pro standalone/local and microservice; Enterprise distributed/cloud-native.

Neither `WAYANG_MODE` nor `WAYANG_PROFILE` is the Studio product-mode selector. A runtime profile selects enabled feature families, not the semantic type of a project.

## 2. Repository baseline inspected

The audit inspected the current `main` source and the existing architecture/release/profile documentation.

| Area | Existing implementation | Assessment |
|---|---|---|
| Project | `Project` and tenant-scoped `ProjectStore` exist | Useful workspace root, but definition ownership is indirect |
| Definition documents | `StoredDefinition`, `DefinitionStore`, draft revision CAS, immutable published version numbers | Good versioning foundation; document envelope and deep immutability need strengthening |
| Definition kinds | Legacy enum plus `DefinitionTypeDescriptor`, `DefinitionTypeProvider` and `DefinitionTypeRegistry` in `wayang-api-core` | Built-in namespaced types and a ServiceLoader contribution seam now exist; persistence/API storage is still enum-backed |
| Studio metadata | `studio.projectId`, layout, tags, UI metadata are embedded in each document and stripped by `Studio.executable` | UI/execution separation is valuable; project association should become first-class |
| Process graph | `ProcessModel`, `Element`, `SequenceFlow`, `ProcessCompiler` | A BPMN-oriented acyclic graph with explicit validation; must not become the universal graph model |
| Node palette | Static `NodeCatalog` keyed by BPMN `ElementType`; schemas describe config and connection counts | Current palette is process-centric, not a general multi-mode node/port registry |
| Runtime components | `ComponentDescriptor`, `ComponentRegistry`, plugin manifests, component config schema and UI hints | Strong runtime component catalog foundation |
| Process-to-component mapping | `ComponentRequirements` maps BPMN `ElementType` values to component IDs | Useful adapter seam, but mapping is still process-specific |
| Execution capabilities | `ComponentExecutionCapabilities` declares modes, state model, portability, cancellation, idempotency, affinity and resource hints | Metadata contract exists; it explicitly does not schedule, authorize, load or route execution |
| Runtime profiles | `WAYANG_PROFILE` and feature gates support full, automation, integration, agentic and custom profiles | Useful packaging/runtime filter; not a Studio mode registry |
| Release pipeline | Published definitions, component lock, artifact lock, target-specific generated projects and selective connector wiring | A real Phase 2 foundation; generated targets and their deployment guarantees still require target-specific verification |
| Domain engines | BPMN/process, DMN, agent, EIP and Gamelan/Andalus adapters are separate modules | Correct direction: preserve domain and engine ownership |

Relevant implementation locations:

- `wayang-api-core/.../api/project/Project.java`, `ProjectStore.java`
- `wayang-api-core/.../api/definition/StoredDefinition.java`, `DefinitionStore.java`, `DefinitionKind.java`, `Studio.java`, `NodeCatalog.java`
- `wayang-business-process/.../bpmn/ProcessModel.java`, `Element.java`, `ProcessCompiler.java`
- `wayang-runtime/.../runtime/ComponentDescriptor.java`, `ComponentRequirements.java`, `ComponentExecutionCapabilities.java`, `ComponentExecutionCapabilityRegistry.java`
- `docs/ARCHITECTURE.md`, `docs/EDITIONS.md`, `docs/PROFILES.md`, `docs/RELEASE.md`

## 3. Main gaps and risks

### 3.1 Project ownership is implicit

Today a definition associates to a project through `studio.projectId` inside the document. `StoredDefinition` and the `DefinitionStore` operations do not expose a first-class project reference. This creates avoidable risks:

- project deletion/rename and definition membership are not governed by one explicit contract;
- listing and authorization by project require interpreting document metadata;
- imports, exports and future cross-project references need extra conventions;
- a document can be saved without a project association.

**Direction:** retain the UI-only `studio` metadata for layout and editor preferences, but make tenant/project ownership part of definition metadata and store operations. Enforce tenant + project membership at the persistence boundary. Define explicit behavior for project deletion (reject while non-empty, archive, or cascade only by explicit operation).

### 3.2 Definition kind is transitioning from a closed enum

The legacy `DefinitionKind` enum remains the persistence/API compatibility vocabulary. M1.3 now adds `DefinitionTypeDescriptor`, `DefinitionTypeProvider` and `DefinitionTypeRegistry` in `wayang-api-core`.

The registry exposes stable namespaced identifiers (`wayang.process/v1`, `wayang.agent/v1`, and so on), resolves legacy enum aliases, validates documents against registered JSON schemas, and discovers trusted provider implementations through Java `ServiceLoader`. Duplicate type identifiers and duplicate provider IDs fail fast. Descriptors take a deep immutable schema snapshot.

**Status: persistence bridge implemented in the M1.3 follow-up.** `StoredDefinition` and `DefinitionSummary` now expose canonical `apiVersion` while retaining legacy constructors. `DefinitionStore` has canonical type-ID overloads; built-in enum methods remain intact. In-memory and JDBC stores persist extension types, and JDBC uses separate `wayang_typed_definition_draft` / `wayang_typed_definition_version` tables so existing enum-backed tables and installations are not rewritten. `WayangApi` and `/api/v1/typed-definitions` expose tenant/project-authorized draft, publish, list and version operations with registered-schema validation. The old `/api/v1/definitions/{kind}` routes remain compatible. The shared store contract now exercises extension round-trips.

This does not yet make an extension type executable: a capability pack still needs its own compiler/validator/execution adapter and Studio designer contribution. Provider discovery loads trusted code from the deployment classpath; it is not a remote marketplace installer. JDBC schema initialization must apply the updated `schema-definitions.sql` so the two typed tables exist.

### 3.3 One palette currently describes BPMN elements

`NodeCatalog` is keyed by `ElementType` and describes BPMN config schemas and incoming/outgoing connection counts. That is right for the current process editor, but it is not enough for:

- agent nodes with tools, memory, model and structured input/output;
- integration nodes with endpoint, message, delivery and EIP semantics;
- data/storage nodes reusable across workflows and RAG pipelines;
- media nodes with large asset inputs, model and GPU requirements;
- business decision and human-task nodes with their own contracts.

**Direction:** keep the BPMN `NodeCatalog` as a BPMN-specific catalog. Add a neutral, extension-contributed **Node/Port Descriptor** registry for designer palettes and graph validation. Domain packs provide their own descriptors and graph semantics.

### 3.4 Config schema is not a data-port contract

`ComponentDescriptor.configSchema` describes configuration fields. It does not define typed graph inputs/outputs, connection compatibility, cardinality, nullability, streaming behavior or the distinction between an absent value and a configured value.

Do not overload JSON Schema `required` for both configuration and graph data inputs.

**Required input behavior (important):** a node input marked mandatory should normally produce a visible diagnostic when it is unconnected or resolves to null; it must not automatically prevent the user from saving, testing or publishing the entire workflow. Each port needs an explicit validation/presence policy. A true execution precondition may be blocking, but advisory missing-input diagnostics are the default for ordinary data ports. At runtime, the component may return a typed missing-input outcome if it cannot proceed.

### 3.5 Component descriptors and graph-node descriptors are different

A runtime component is an implementation/deployable unit. A graph node is a domain-level authoring construct. They may map one-to-one, one-to-many, or be implemented by a composite.

**Direction:** do not make the component catalog the only Studio palette. A node descriptor references one or more implementation requirements, while retaining its own domain semantics, ports, editor hints and validation behavior.

### 3.6 Execution capability metadata is not distributed execution

The execution-capability registry validates declarations for exact component versions. The code comments explicitly state that this metadata does not choose workers or load plugins. The profile documentation also says there is no placement router, worker protocol or dynamic plugin installer yet.

**Direction:** treat `EMBEDDED`, `ISOLATED_LOCAL`, `REMOTE` and `CLOUD_NATIVE` as declarations only. Before Enterprise routing is implemented, add a versioned invocation protocol, capability advertisement, authenticated registration, lease/fencing, readiness, bounded dispatch, cancellation, backpressure and graceful drain. Do not infer remote execution from a descriptor.

### 3.7 Published document immutability needs a deep boundary

`StoredDefinition` wraps the top-level document map as unmodifiable. Nested maps/lists may still be mutable if callers retain references. Published versions are described as immutable, so the persistence boundary must defensively copy or canonicalize the complete JSON tree on write and on read.

**Direction:** add deep JSON immutability/copying and tests that mutate nested source and returned values. This should be addressed before content-addressed artifacts, signatures or cross-service caching rely on document immutability.

## 4. Target contract model

The following is the recommended direction, not an assertion about current code.

### 4.1 Project / workspace

A project is the durable workspace boundary:

- `tenantId`, `projectId`, name, description, owner/audit metadata;
- optional default Studio experience and enabled authoring capabilities;
- references to one or more domain documents;
- project-level variables, environment/configuration references and policy bindings;
- explicit lifecycle (active, archived) and deletion rules.

A project may contain multiple document kinds and participate in Intelligent Business composition. Do not constrain a project to exactly one product mode.

### 4.2 Versioned domain document envelope

Use a stable envelope with a domain-owned `spec`:

```json
{
  "apiVersion": "wayang.agent/v1",
  "kind": "Agent",
  "metadata": {
    "tenantId": "tenant-a",
    "projectId": "customer-support",
    "id": "support-agent",
    "name": "Support Agent",
    "labels": {}
  },
  "spec": {},
  "studio": {
    "layout": {},
    "tags": []
  }
}
```

The example is illustrative. `DefinitionTypeRegistry` currently registers built-in aliases for `PROCESS`, `DECISION`, `AGENT`, `PIPELINE` and `SKILL`; its descriptors are the initial schema registry seam. Preserve backward compatibility for existing documents through explicit adapters/migrations. Full custom-type persistence requires the follow-up string-keyed store contract described in §3.2. Studio metadata remains excluded from executable compilation.

### 4.3 Node and port descriptor

A neutral descriptor should include:

- stable namespaced node type and descriptor version;
- owning domain/mode and category;
- display metadata and editor/UI hints;
- typed input and output ports (schema/type reference, cardinality, nullability, streaming/batch semantics);
- explicit presence/validation policy per port;
- configuration schema, separate from data ports;
- graph constraints and domain validator identifier;
- implementation requirement(s), component version range and execution capabilities;
- resource hints, security classification and documentation.

Illustrative shape:

```json
{
  "type": "wayang.rag.retrieve",
  "version": "1.0.0",
  "domain": "agent",
  "inputs": [
    {
      "id": "query",
      "type": "text",
      "required": true,
      "presencePolicy": "ADVISORY"
    },
    {
      "id": "knowledge",
      "type": "wayang.knowledge.collection",
      "required": true,
      "presencePolicy": "ADVISORY"
    }
  ],
  "outputs": [
    { "id": "documents", "type": "wayang.document.list" }
  ],
  "configSchema": {
    "type": "object",
    "properties": {}
  },
  "implementation": {
    "component": "wayang.rag.retrieve",
    "version": "^1.0"
  }
}
```

A missing mandatory input should be shown in the editor diagnostics. It is blocking only when the descriptor explicitly says `BLOCKING` or a domain validator establishes a hard execution precondition.

### 4.4 Capability pack and designer extension

A capability pack should be independently versioned and declare:

- pack ID/version and compatible Wayang contract/API versions;
- supported document kinds and schema versions;
- node descriptors, validators and migrations;
- designer contributions (palette groups, forms, inspectors, specialized editors);
- runtime component requirements and dependency closure;
- engine adapters and supported execution modes;
- permissions, secrets/configuration requirements and resource needs;
- compatibility and deprecation policy.

The design-time contribution must not require loading runtime implementation code into the Studio server. The runtime artifact includes only the selected pack's required execution dependencies.

## 5. Contract ownership boundaries

| Contract | Owner | Must not own |
|---|---|---|
| Project and document envelope | Wayang neutral core | BPMN/agent/EIP semantics |
| Domain schema and graph validation | Domain capability pack | Generic runtime placement |
| Node/port descriptor | Wayang descriptor SPI + domain pack | Concrete engine state |
| Component descriptor and implementation | Runtime component SPI | Studio project lifecycle |
| Execution capability declaration | Runtime SPI | Actual worker scheduling |
| Artifact/dependency lock | Publisher/compiler | Runtime execution state |
| Durable process state/retries/timers | Selected workflow engine (Gamelan for delegated durable workflows) | Duplicate retry loops in adapters |
| Agent execution | Andalus adapter or explicitly selected agent invoker | BPMN process lifecycle |
| Endpoint/EIP delivery | Integration engine/connector | Agent memory or BPMN state |
| Studio product mode | Studio mode registry | `WAYANG_MODE` server operating switch |

## 6. Recommended M1 implementation sequence

Do not replace all current models in one migration. Introduce compatible seams in this order:

1. **Document immutability and envelope compatibility** — deep immutable snapshots and regression coverage are implemented; canonical envelope/API-version persistence remains follow-up work.
2. **First-class project association** — existing project association is retained and project-reference integrity is being hardened across drafts and published versions (see the dedicated M1.2 change).
3. **Extensible document-kind registry** — initial descriptor/provider/registry contract is implemented; next add string-keyed persistence and explicit legacy migration/unknown-type behavior. Schema validation is available through the registry; per-kind compiler adapters and migrations remain future contributions.
4. **Neutral node/port descriptor SPI** — descriptor, typed-port, provider and registry foundations are implemented; BPMN `NodeCatalog` remains the source of BPMN metadata. Studio palette integration and graph-level port validation remain follow-up work.
5. **Capability-pack and designer contribution contract**
   - define pack manifest, version compatibility and Studio extension metadata;
   - do not yet implement dynamic remote plugin installation.
6. **Artifact contract alignment**
   - bind project/document versions, pack versions, component versions and dependency closure into a deterministic manifest/lock;
   - preserve Community all-in-one behavior and Pro/Enterprise target-specific packaging.

## 7. Acceptance criteria for the foundation

- A project can contain a BPMN process, DMN decision, agent, integration pipeline and reusable storage/knowledge resources without conflating their document schemas.
- Existing published documents remain readable and executable through a compatibility adapter.
- A document cannot be attached to a project in another tenant.
- A project deletion cannot silently orphan definitions.
- Nested mutation cannot alter a stored or published document.
- The BPMN designer continues to use BPMN semantics and its existing catalog.
- A capability pack can contribute a new node descriptor without adding a new constant to a central BPMN enum.
- A node can declare typed required inputs; missing input is visible as an advisory diagnostic by default and only blocks when explicitly configured as a hard precondition.
- A component config schema is validated separately from its data ports.
- A component's remote/cloud capability declaration is not treated as proof that a worker router exists.
- Community still runs the integrated all-in-one path; Pro/Enterprise releases remain independently deployable and include only the dependencies resolved for that release.
- Every capability is labelled implemented, partial, proposed or verified with the evidence level stated.

## 8. Out of scope for this M1 audit

- Selecting a final BPMN engine or claiming full BPMN 2.0 conformance.
- Implementing Enterprise service discovery, worker placement or HA.
- Dynamic installation of arbitrary third-party code.
- Forcing all graph types into `ProcessModel` or `ExecutionPlan`.
- Moving Gamelan, Andalus or Iket responsibilities into Wayang's neutral core.
- Changing Community edition into a distributed deployment.

M1.4 has established the neutral node and typed-port descriptor registry foundation (see §10). The next foundation slice is **M1.5 — capability-pack and mode registry**, including designer contributions and explicit domain validator/compiler bindings. Continue to keep BPMN's existing `NodeCatalog` as a BPMN-specific implementation rather than replacing it with a universal canvas catalog.


## 9. Extension ecosystem dependency

The neutral node/port descriptor, document-kind registry, capability-pack contract and deterministic artifact lock are also the foundation for a future collaborator marketplace. The detailed target architecture is documented in [Extension Platform and Collaborator Marketplace](EXTENSION-PLATFORM-AND-MARKETPLACE.md). Reuse the existing runtime plugin/extension contracts; do not create a second plugin manager or marketplace-specific component identity system.


## 10. M1.4 — neutral node and typed-port registry

**Implementation status: foundation implemented on the M1.4 branch; verification pending.**

The new wayang-api-core contracts are:

- NodeDescriptor: stable namespaced typeId, semantic descriptorVersion, domain, capability-pack attribution, legacy alias, config schema, ports and immutable editor/domain attributes.
- NodePortDescriptor: direction, schema reference, required/optional, nullable, single/many cardinality, connection limit, streaming flag and explicit missing-input policy.
- NodeDescriptorProvider / NodeDescriptorRegistry: trusted ServiceLoader contribution boundary with deterministic duplicate provider/type rejection.
- BpmnNodeDescriptorAdapter: compatibility projection of the existing BPMN NodeCatalog into neutral descriptors. The BPMN catalog and ElementType remain authoritative for BPMN graph rules, wait behavior and execution mapping.

Required data inputs default to ADVISORY; BLOCKING is explicit and cannot be assigned to an optional input. Configuration schemas remain independent from graph ports. The descriptor registry does not execute nodes, validate domain-specific graph topology, resolve schema references, or imply runtime placement.

**Not yet implemented:** Studio palette consumption of the neutral registry, schema-reference resolution/compatibility checks, graph-level port validation, domain-specific node providers (Agent/ESB/Storage), and generated-runtime dependency resolution. The first-class Storage/File node remains a capability-pack contribution to be delivered in a later slice; this registry provides its contract seam without hard-coding a storage backend into core.

Tests have been added for BPMN catalog adaptation, port semantics, duplicate rejection, immutable metadata and unknown type behavior. Build/test status is pending until the module test command is run.


## 11. M1.5 — capability-pack and Studio mode registry

**Studio authoring registry implemented; runtime pack installation and project dependency resolution remain proposed.**

The existing Studio capability manifest is the design-time inventory and now explicitly associates built-in contributions with Studio modes. `StudioModeRegistry` provides a read-only mapping from the existing modes (`all`, `agent`, `process`, `integration`) to capability IDs. A manifest with no mode association is shared across specific modes; `all` includes every registered capability. The registry is exposed through Riverpod and validates unknown mode references before building.

Current built-in associations:

- Agent Builder: Agents and Skills
- Business Automation: BPMN, DMN and Agents (agent tasks are usable from process design)
- Integration / ESB: Pipelines
- Everything: all built-in capabilities

This registry is an authoring/navigation projection only. It does not enable server `Profile.Feature` values, grant runtime permissions, make an engine available, or affect the generated dependency closure. The Flutter Studio manifest remains distinct from the JVM runtime `PluginManifest`; the two are not yet a shared package contract. The existing `WayangExtension`, definition-type and node-descriptor provider SPIs remain the trusted code-contribution boundary.

**Remaining work:** external declarative pack discovery, cross-manifest compatibility validation, project-specific capability activation, operation/permission governance, signed package provenance, and runtime dependency resolution. Do not describe these as implemented.

The next slice is **M1.6 — artifact manifest and dependency-lock alignment**: bind immutable document versions, selected capability contributions, exact component versions and transitive artifact closure into a deterministic release manifest without including authoring-only assets.


## 12. M1.6 — release provenance and dependency-lock alignment

**Initial provenance manifest implemented; full contract alignment remains partial.**

Generated releases now contain `wayang.release-manifest.json` (`wayang.release-manifest/v1`). It deterministically binds the source workspace digest and exact published definition versions to the selected target, runtime version, resolved component inventory, connector types, required secret references (names only), and the component/project-graph/artifact lock digests. Its canonical SHA-256 is calculated with the digest field omitted. It is separate from `release.json` (human/inspection metadata) and from the signed `wayang.artifact-digests` manifest (POM/JAR byte integrity).

The initial implementation deliberately reports contract inputs that the current `wayang.workspace/v1` export cannot prove: tenant/project IDs, selected capability-pack versions and node-descriptor versions. It does not invent these values. Binary checksums remain separately authenticated by the existing Ed25519 artifact-digest manifest.

**Remaining M1.6 work:** extend the workspace/export contract to carry tenant/project identity, pack IDs and exact versions, node type IDs and descriptor versions, and engine adapter requirements; validate these against trusted registries; add a signature/provenance policy for the complete release envelope; reconcile Gamelan/Quarkus target metadata; and test end-to-end reproducibility and tamper detection across all release files. Maven external dependency mediation, provenance and checksums also remain a separate gap documented in [release artifact resolution](release-artifact-resolution.md).

The next M1.6 iteration should close the missing source-contract inputs before M2 starts; this PR is the first implementation seam, not completion of M1.6.


## 13. M1.6.2 — workspace provenance contract

**Source identity and typed inventory schema implemented; trusted inventory resolution remains pending.**

Workspace exports include an optional `provenance` object containing source tenant/project identity and typed arrays for capability-pack versions, node descriptor versions (including owning pack/version), and engine adapter versions. The fields are an additive extension to `wayang.workspace/v1`; legacy v1 bundles remain accepted. Import does not use source identity as a destination selector or authorization claim.

The export service currently emits `inventoryStatus: not-resolved` with empty inventory arrays because there is not yet a trusted bridge from selected Studio capability manifests to server-side node and engine registries. The release parser validates the schema, SemVer values and duplicate identifiers; the generated `wayang.release-manifest/v1` binds any supplied provenance.

**Remaining:** implement trusted resolution of project-selected packs and referenced node descriptors, resolve engine adapters against runtime registrations, distinguish complete from partial inventories, and reject release publication when required runtime inputs are unresolved. Do not treat an empty unresolved inventory as a minimal dependency set.


## 14. M1.6.3 — trusted extension registry contracts

**Trusted capability-pack and engine-adapter registries implemented; project requirement extraction and release enforcement remain pending.**

The API core now exposes a server-side `CapabilityPackRegistry` backed by trusted `NodeDescriptorProvider` service providers. It validates descriptor ownership and resolves only exact pack versions. The provider SPI adds `capabilityPackVersion()` with a null default so existing providers remain source-compatible; legacy providers without a version remain discoverable but cannot satisfy exact release requirements.

A separate `EngineAdapterRegistry` loads trusted `EngineAdapterProvider` contributions. Adapter descriptors declare exact versions, provider ownership, engine identity and required runtime-component roots. Those roots are intended to be resolved through the existing profile-aware `ComponentRegistry`, which remains the authority for runtime component availability and transitive closure.

Both registries reject duplicate identities and invalid versions and do not load code, grant permissions, or trust imported Studio manifests. These contracts establish the authoritative inventory side of M1.6.3.

**Remaining:** extract required node types and engine adapters from published definitions using domain-owned parsers; map every required node to its owning pack and exact descriptor version; resolve adapter runtime-component roots against the release target's profile; produce a deterministic complete/partial/unresolved inventory; and block publication for unresolved required dependencies. No publish-time behavior is changed by this registry-contract slice.


## M1.6.3.2 — Trusted workspace dependency resolution

WorkspaceReleaseDependencyResolver accepts typed requirements extracted by domain-owned parsers and resolves them against the server's NodeDescriptorRegistry, CapabilityPackRegistry, EngineAdapterRegistry, and profile-specific ComponentRegistry. It verifies exact descriptor, pack, and adapter versions, verifies that the trusted pack contributes the requested descriptor, and expands runtime roots into a dependency-first component closure. It does not parse Studio JSON or trust inventory supplied by an imported workspace. PROCESS, DECISION, AGENT, PIPELINE, and SKILL parsers remain responsible for their own extraction semantics. Missing or mismatched requirements fail closed. Domain-parser wiring into export and publishing remains the next integration slice.
