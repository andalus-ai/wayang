# Release artifact resolution

Wayang release generation now emits two separate locks:

- `component-lock.json` records workflow-level component contracts.
- `project-dependency-graph.json` records each published definition's direct component roots, the project's selected connector names, and the exact component dependency edges. It is bound to the component lock digest.
- `artifact-lock.json` records the internal Wayang Maven modules selected by the packaging catalog, their versions, direct internal dependencies, roots, and a canonical SHA-256 digest.

The artifact catalog is intentionally located in `wayang-publish`. Maven coordinates are a packaging concern and must not leak into the runtime-neutral `ComponentDescriptor` SPI in `wayang-runtime`.

## Trusted extension artifact contributions

The publisher now exposes `ReleaseArtifactContributionProvider` as a build-time
ServiceLoader SPI. A trusted provider contributes component-to-artifact roots
and internal Wayang artifact dependency edges. The catalog merges these
contributions with built-in mappings, rejects duplicate provider identities,
duplicate contribution keys and attempts to override built-in mappings, and
then runs the same deterministic closure and lock generation path.

Providers are discovered from the publisher's configured class loader. They
are not loaded from workspace bundles, generated application archives or
Studio-supplied metadata. This is an extension point for installed, trusted
publisher extensions, not a remote plugin installer.

The contribution contract currently describes internal Wayang Maven modules
only. It does not yet resolve arbitrary third-party Maven coordinates, external
repository provenance, artifact checksums/signatures, optional dependency
mediation or a complete Maven lock. Those remain separate follow-up work and
must not be represented as solved by the component/artifact locks.

Extension component mappings are used consistently by both dependency closure resolution
and the separate POM-root declaration path. Provider contributions are validated for
canonical component/artifact identifier syntax and non-empty component roots before the
immutable registry snapshot is accepted.

## Current resolution model

The generated standalone/service project uses `wayang-embed` as its entry-point artifact. The Gamelan target uses `wayang-gamelan-worker`. Component mappings add relevant modules such as `wayang-connectors` and `wayang-multimodal`. The resolver expands the audited internal module dependency graph, fails closed for an unmapped component, and emits stable sorted output.

The project dependency graph is a project-aware projection of the existing component registry resolution; it does not introduce a second component resolver. It lets release inspection answer which definition selected a component and which dependency edges complete that component closure. The graph is deterministic and its digest is repeated in `release.json`.

```mermaid
flowchart LR
  B[Published workspace bundle] --> D[Definition-to-component roots]
  D --> R[Profile-filtered ComponentRegistry]
  R --> C[component-lock.json]
  C --> G[project-dependency-graph.json]
  C --> A[ReleaseArtifactCatalog]
  A --> L[artifact-lock.json]
  G --> M[Release metadata]
  L --> M
```

The graph contains sorted definition records, their direct component roots, the full locked component inventory, explicit component dependency edges, selected connector names, trigger identity/type/source/provider metadata, the component-lock digest, and its own SHA-256 digest. It also attributes known cross-definition references: BPMN `AGENT_TASK` elements to `AGENT` definitions and `BUSINESS_RULE_TASK` elements to `DECISION` definitions; `AGENT` definitions to referenced `SKILL` definitions; agent/skill tool bindings and process service nodes to connector types; nested EIP `call` steps to their connector types; and RAG bindings to named knowledge bases and embedder types. Missing targets are listed separately in `unresolvedReferences` when graph generation is reached; they are never represented as resolved dependency edges. In the current publisher path, missing skills are rejected earlier by `ReleaseDefinitions`, while missing process-to-agent and process-to-decision targets are retained as unresolved graph diagnostics. Connector references record only the connector type, a non-secret binding identifier, and the schema path. RAG references record the configured knowledge-base name and embedder type, never embedder credentials or the rest of the config. File-storage connector use is attributed to the filesystem backend; the generated runtime still requires operator-provided `WAYANG_FILES_DIR` or `WAYANG_STATE_DIR` configuration. Trigger metadata is descriptive; trigger-specific packaging requirements remain handled by the publisher's trigger analysis. The graph contains no workflow payloads, secret values, or Studio editor dependencies.

```mermaid
flowchart LR
  P[PROCESS definition] -->|AGENT_TASK config.agent| A[AGENT definition]
  P -->|BUSINESS_RULE_TASK config.model| D[DECISION definition]
  A -->|skills[]| S[SKILL definition]
  A -->|tool.type| C[External connector type]
  P -->|EIP_TASK pipeline.call| C
  P -->|SERVICE_TASK rag-*| K[Named knowledge base]
  K -->|embedder.type| E[Embedder type]
  P -->|file-* connector| F[Filesystem backend]
  P -->|BPMN element types| R[Component roots]
  A --> G[Project dependency graph]
  S --> G
  D --> G
  C --> G
  K --> G
  E --> G
  F --> G
```

This slice records only reference shapes confirmed by the current release schemas. EIP `call` steps are traversed through nested `choice`, `multicast`, and `guard` structures with a bounded walk; inline built-in processors do not become fake definition nodes. The connector and storage/backend edges are descriptive: they do not by themselves prove that every connector implementation, external service, vector store, embedding endpoint, or filesystem mount is present in the target deployment. The publisher now fails closed on unresolved required in-bundle references (`PROCESS_AGENT`, `PROCESS_DECISION`, and `AGENT_SKILL`) before writing the release artifact. External infrastructure references such as named knowledge bases, embedder endpoints, and filesystem mounts remain deployment prerequisites rather than missing bundle definitions.

The publisher's `artifact-lock.json` remains the deterministic internal Wayang coordinate contract. Generated standalone/service and Gamelan POMs now bind the CycloneDX Maven plugin to `verify`; the plugin resolves the generated project's Maven dependency graph and emits a CycloneDX 1.6 JSON SBOM at `target/bom.json`, including compile and runtime scopes while excluding provided, system and test scopes. The generated `scripts/verify-release-dependencies.py` runs `mvn -B -DskipTests verify`, then compares every resolved `tech.kayys.wayang` coordinate and every internal Wayang-to-Wayang dependency edge in the SBOM against the internal artifact lock. It writes `target/release-dependency-verification.json` with both digests, component counts, and missing/unexpected internal artifacts, and exits non-zero on mismatch.

This is the first Maven-backed effective-runtime check, not yet a full external Maven lockfile. The CycloneDX SBOM records the selected resolved dependency graph, including external components and their dependency relationships. Maven's conflict mediation is reflected in the selected graph; evicted conflict candidates, repository provenance, artifact download checksums/signatures, and reproducibility of mutable remote repositories are not yet separately locked or audited. The internal artifact catalog must remain synchronized with the Maven-resolved Wayang modules, and a mismatch intentionally fails the verification command.

## Canonical release provenance manifest

Every generated release now includes `src/main/resources/wayang/release-manifest.json` (`wayang.release-manifest/v1`). This is the source-to-runtime provenance envelope, distinct from the existing `release.json` display/inspection summary and the signed `wayang.artifact-digests` binary-integrity manifest.

The provenance manifest binds:

- the source workspace format, source bundle SHA-256 and project display name;
- every carried published definition, sorted by kind and ID, with its exact published version;
- deployment target and Wayang runtime version;
- the resolved component inventory, connector types and required secret references (names only);
- the component-lock, project-dependency-graph and artifact-lock digests;
- a canonical SHA-256 over the manifest with its own `sha256` field omitted.

Map keys and set-like lists are canonicalized before hashing. The manifest contains secret *references*, never secret values. It does not claim to be a detached signature or a binary artifact digest list; those trust boundaries remain with the signed artifact-digest manifest.

The current `wayang.workspace/v1` export does not carry tenant/project IDs, capability-pack versions or node-descriptor versions. The manifest records these as unresolved contract inputs rather than inventing values. The runtime Maven coordinates are exact to the current artifact lock; component IDs are exact to the component lock. Gamelan version and Quarkus version remain represented in the existing `release.json` for the Gamelan target and are not yet promoted into the new provenance envelope.

## Important current limitation

The existing POM graph is not yet component-minimal. `wayang-embed` depends on `wayang-runtime`, and `wayang-runtime` currently depends on the BPMN, DMN, EIP, and agent modules. Consequently even a simple release currently resolves those modules transitively. The lock records that fact instead of claiming that those modules have been pruned.

The generated POM still uses target-specific dependency templates, but publish now parses the generated XML and verifies that its direct Wayang dependencies exactly match the artifact lock's separate `pomRoots` list, with every Wayang version bound to `${wayang.version}`. The lock's `roots` continue to represent component-selected artifact roots; `pomRoots` records the actual direct Wayang dependencies declared in the generated POM. Both sets are included in the locked artifact closure. Duplicate, missing, extra, or version-divergent direct Wayang declarations fail release generation. This is a root-consistency check only: it does not resolve Maven transitive dependencies, imported BOM mediation, exclusions, optional dependencies, classifiers, or external repositories.

## Next steps

1. Extend definition-level attribution for DMN decision references, nested EIP pipelines/processors, and storage/RAG backend and embedding/retrieval bindings.
2. Add publish-time blocking policy for unresolved required references and reconcile agent tool connector types with selected connector implementations and component roots.
3. Add explicit artifact contribution metadata for third-party extensions, without coupling runtime SPI to Maven.
3. Audit Maven's selected conflict mediation, evicted versions, repository provenance and immutable artifact checksums/signatures; add a reproducible external dependency lock.
4. Split the runtime into smaller deployable modules only where code/package boundaries permit it, then prove that a minimal workflow excludes unrelated runtime features.
5. Validate the generated CycloneDX SBOM against packaged runtime contents and container layers, not only Maven's resolved coordinates.


## Workspace provenance contract (workspace/v1 extension)

Workspace exports now carry an optional `provenance` object while retaining `formatVersion: 1`, so existing workspace/v1 consumers remain compatible. The export service always records `sourceTenantId` and `sourceProjectId` as source lineage. These are informational provenance fields only: import never treats them as a destination project selector or authorization claim.

The inventory contract has three typed collections:

- `capabilityPacks`: exact pack ID and semantic version;
- `nodeDescriptors`: exact node type ID, descriptor semantic version, owning capability-pack ID and pack version;
- `engineAdapters`: exact adapter ID and semantic version.

The current export path does not yet have a trusted server-side resolver connecting Studio's selected capability manifests to the JVM node/engine registries. Therefore it emits `inventoryStatus: not-resolved` and empty inventory arrays; this is deliberately not interpreted as a claim that no packs, nodes or adapters are required. A future trusted resolver may set `partial` or `resolved` with exact entries. The release parser validates identifiers, semantic versions and duplicate entries, and the release provenance manifest preserves these values. Legacy bundles without the optional object remain accepted.


## M1.6.3.2 — Trusted workspace dependency resolution

WorkspaceReleaseDependencyResolver accepts typed requirements extracted by domain-owned parsers and resolves them against the server's NodeDescriptorRegistry, CapabilityPackRegistry, EngineAdapterRegistry, and profile-specific ComponentRegistry. It verifies exact descriptor, pack, and adapter versions, verifies that the trusted pack contributes the requested descriptor, and expands runtime roots into a dependency-first component closure. It does not parse Studio JSON or trust inventory supplied by an imported workspace. PROCESS/BPMN and typed-definition extraction currently supply requirements to the shared resolver; dedicated provider-owned extraction for additional DMN, Agent/Skill and EIP Pipeline document shapes remains a follow-up. Missing or mismatched requirements fail closed.

## M1.6.3.3 — Profile-aware trusted requirement enforcement

The release service now parses the requested deployment profile before resolving workspace requirements. It builds the component catalog from built-in components plus server-installed extensions enabled for that profile, then passes the catalog to `WorkspaceReleaseDependencyResolver`.

The existing domain extraction path supplies exact node descriptor and engine-adapter requirements from the published workspace and trusted registries. The shared resolver verifies exact descriptor, capability-pack and adapter versions, confirms pack ownership, and resolves the runtime-component dependency closure. A release is rejected when a required component is unavailable in its selected profile; it cannot silently produce a package with an incomplete component inventory.

The resulting direct runtime component roots are written to the workspace `requires.runtimeComponents` field. `ComponentLockfile` now includes those roots alongside BPMN and connector roots and resolves them through the same profile-filtered `ComponentRegistry`. This closes the previous gap where trusted node/adapter runtime roots were present in provenance but omitted from the generated component lock.

Imported provenance remains informational and is never used as dependency authority. The design server re-extracts the requirements for each release. The generated component lock remains the single component-closure authority; the Maven artifact catalog remains a separate packaging concern.

This integration currently covers the existing PROCESS/BPMN legacy-node extraction and typed-definition node extraction. Domain-specific providers for additional DMN, Agent/Skill and EIP Pipeline document shapes should contribute extraction semantics through a dedicated SPI in the next slice; no assumptions about their internal document structures are made here.


## Domain-owned requirement extraction (M1.6.3.4)

Release provenance extraction is delegated to the trusted
`DefinitionRequirementExtractor` SPI. A provider owns the interpretation of a
definition family's document shape and returns typed node references; it does
not select versions or decide whether a runtime profile can satisfy them.

Providers are discovered through Java `ServiceLoader` using
`DefinitionRequirementExtractorProvider`. Each provider has a stable ID and
contributes extractors keyed by canonical definition `apiVersion`. Duplicate
provider IDs, duplicate apiVersion ownership, null contributions, and missing
extractors fail closed. Process, decision, agent, pipeline, and skill formats are contributed by
providers packaged with their owning domain modules. Extension definition
types must contribute their own extractor; the resolver does not guess a
universal `nodes` or `elements` shape for unknown types.

The extractor emits node identities only. The existing trusted node descriptor,
capability-pack, engine-adapter, and component registries remain the sole
authorities for exact versions and profile-aware runtime closure. Domain
extractors therefore cannot introduce arbitrary runtime components or bypass
the shared dependency resolver.


## Extractor registry lifecycle (M1.6.3.5)

The API server composes a single immutable
`DefinitionRequirementExtractorRegistry` when it creates a
`ReleaseService`. The default constructor discovers service providers once
through the configured class loader. The registry itself contains no domain
built-ins; it is populated only by provider artifacts present on the runtime
classpath.
Embedded deployments and tests may inject an explicit registry alongside the
capability-pack and engine-adapter registries.

A release plan and a release build use the same composed registry; they do not
rediscover providers per request. This makes provider visibility deterministic
for the lifetime of the service and gives tests and embedded hosts a way to
compose a deliberately restricted trusted set. A missing extractor remains a
fail-closed release error.

The SPI lives in the dependency-light `wayang-definition-spi` module, below
the domain modules in the dependency graph. Process, DMN, Agent/Skill, and
Integration modules each contribute a provider through their own
`META-INF/services` entry. API core consumes the SPI through the runtime
composition but has no reverse dependency on the domain modules. A generated
runtime that omits a domain module also omits its provider; definitions owned
by that module then fail closed as unsupported. The common structural helper
lives beside the contract, while each provider owns its canonical apiVersion
and extraction policy.


## Domain provider packaging (M1.6.3.6)

The extractor contract, provider contract, immutable registry, and small
structured-document helper are packaged in `wayang-definition-spi`. This
module has no dependency on API core, runtime, or any domain implementation.
That placement avoids a dependency cycle: domain modules can implement the
SPI, while the API service can consume it through the composed runtime.

The current provider ownership is explicit:

- `wayang-business-process`: `wayang.process/v1`, including legacy
  `elements[].type` references;
- `wayang-dmn`: `wayang.decision/v1`;
- `wayang-agent`: `wayang.agent/v1` and `wayang.skill/v1`;
- `wayang-integration`: `wayang.integration.pipeline/v1`.

Each module owns its service descriptor and provider implementation. The
registry no longer appends a central built-in provider. Discovery therefore
reflects the actual runtime classpath, which is important for generated
minimal-profile artifacts and third-party capability packs. The runtime test
suite verifies that the standard runtime composition discovers all five
currently packaged definition families and does not invent extractors for
unknown apiVersions.

The earlier M1.6.3.4 `ComponentLockfileTest` failure was a test-fixture
regression, not a parser defect: the failing workflow commit
`041b7fa1c3661b057967aa9880a90610af0a8ec3` supplied
`requires.runtimeComponents` without the required per-definition provenance.
The fixture on the current main branch includes that attribution. Runtime
component roots must remain exactly equal to the union of per-definition
`componentRoots`; relaxing that invariant would reintroduce an untrusted
dependency path.


## Profile-scoped definition providers (M1.6.3.7)

The extractor SPI remains independent of the runtime's `Profile` type. Each
domain provider may declare the profile feature names required to interpret its
definition family. The base Process/BPMN provider declares no optional feature;
DMN declares `dmn`, Agent/Skill declares `agent`, and Integration Pipeline
declares `eip`.

The service composes the complete trusted provider registry once. For each
release plan/build it derives an immutable profile-scoped view from the selected
target profile and passes that view into provenance resolution. This preserves
one-time provider discovery while ensuring the selected deployment profile
cannot resolve definitions owned by disabled domain features. For example,
Automation can resolve Process and Decision definitions but not Agent or
Integration Pipeline definitions; Integration can resolve Process and
Integration Pipeline definitions but not Decision or Agent definitions.
Agentic can resolve Process, Agent/Skill and Integration Pipeline definitions.
Full enables all currently packaged families.

This is a release-time compatibility gate, not a claim that the Maven runtime
has become component-minimal. The current `wayang-runtime` POM still brings
all four domain modules transitively. Physical artifact pruning remains a
separate packaging/runtime modularization task; the profile-scoped registry
prevents a release from accepting a definition whose owning feature is disabled
even while running on the full Studio/server classpath.


## Release lock and project graph consistency (M1.6.4)

Before rendering a generated project, the publisher validates the project dependency graph against the exact component lock. The graph must carry the same lock digest, project roots, and component ID/version inventory. Every definition-attributed root must be present in the locked closure, and every dependency edge must point to a locked component at the exact required version.

Definition roots may be a subset of project roots because the lock can contain shared runtime/bootstrap roots not attributed to one definition. The reverse is never allowed. Missing dependencies, version conflicts, duplicate component identities, stale graph inventories, and lock-digest mismatches fail publication before artifact generation.


## M1.6.5 — Runtime release-manifest integrity gate

The release manifest records SHA-256 digests of the exact packaged workspace bundle,
component lock, project dependency graph, and artifact lock resource bytes. These raw
file digests are separate from the semantic lock digests in the `locks` section. The
manifest's own canonical digest omits its `sha256` field, avoiding self-reference.

Generated Gamelan releases invoke `ReleaseIntegrity.verify` during CDI startup before
parsing the workspace bundle or constructing runtime components. The verifier requires
the complete fixed resource set, verifies the canonical manifest digest, checks each
resource byte digest, and reconciles workspace provenance and semantic lock digests.
Missing or changed files fail startup.

This is an integrity/consistency gate, not a detached authenticity signature: an actor
able to replace the manifest and all referenced files can recompute these hashes.
Detached Ed25519 artifact signing remains a separate trust boundary and must be
verified against an externally trusted key where authenticity is required. The signed
artifact-digest manifest is deliberately not included, avoiding circularity.
