# Release artifact resolution

Wayang release generation now emits two separate locks:

- `component-lock.json` records workflow-level component contracts.
- `project-dependency-graph.json` records each published definition's direct component roots, the project's selected connector names, and the exact component dependency edges. It is bound to the component lock digest.
- `artifact-lock.json` records the internal Wayang Maven modules selected by the packaging catalog, their versions, direct internal dependencies, roots, and a canonical SHA-256 digest.

The artifact catalog is intentionally located in `wayang-publish`. Maven coordinates are a packaging concern and must not leak into the runtime-neutral `ComponentDescriptor` SPI in `wayang-runtime`.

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

The lock currently covers **internal Wayang artifacts only**. It does not resolve external Maven dependencies, repository metadata, classifiers, exclusions, optional scopes, or dependency-management/BOM mediation. It is therefore not a complete Maven lockfile or SBOM.

## Important current limitation

The existing POM graph is not yet component-minimal. `wayang-embed` depends on `wayang-runtime`, and `wayang-runtime` currently depends on the BPMN, DMN, EIP, and agent modules. Consequently even a simple release currently resolves those modules transitively. The lock records that fact instead of claiming that those modules have been pruned.

The generated POM still uses target-specific dependency templates, but publish now parses the generated XML and verifies that its direct Wayang dependencies exactly match the artifact lock's separate `pomRoots` list, with every Wayang version bound to `${wayang.version}`. The lock's `roots` continue to represent component-selected artifact roots; `pomRoots` records the actual direct Wayang dependencies declared in the generated POM. Both sets are included in the locked artifact closure. Duplicate, missing, extra, or version-divergent direct Wayang declarations fail release generation. This is a root-consistency check only: it does not resolve Maven transitive dependencies, imported BOM mediation, exclusions, optional dependencies, classifiers, or external repositories.

## Next steps

1. Extend definition-level attribution for DMN decision references, nested EIP pipelines/processors, and storage/RAG backend and embedding/retrieval bindings.
2. Add publish-time blocking policy for unresolved required references and reconcile agent tool connector types with selected connector implementations and component roots.
3. Add explicit artifact contribution metadata for third-party extensions, without coupling runtime SPI to Maven.
3. Parse effective Maven POM models (including dependency management, exclusions, scopes, optional dependencies, and classifiers) rather than maintaining a hand-copied graph.
4. Resolve Maven's effective runtime dependency graph (including dependency management, exclusions, optional scopes and classifiers) and reconcile it against the internal artifact lock.
5. Split the runtime into smaller deployable modules only where code/package boundaries permit it, then prove that a minimal workflow excludes unrelated runtime features.
6. Generate a complete CycloneDX SBOM from the effective Maven graph and verify package digests/signatures.
