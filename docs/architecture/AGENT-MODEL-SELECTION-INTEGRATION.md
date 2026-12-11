# Agent Builder model selection integration contract

**Status:** Integration contract and source audit; the catalog-backed selector is not implemented.
**Owner:** Wayang Studio consumes the model catalog; Andalus owns application-level model orchestration.
**Related:** [Andalus Model Orchestration](https://github.com/andalus-ai/andalus/blob/main/docs/architecture/MODEL_ORCHESTRATION.md), [AQLI integration boundary](https://github.com/andalus-ai/aqli/blob/main/docs/architecture/ANDALUS_MODEL_ORCHESTRATION_INTEGRATION.md), and the Andalus Framework model-catalog source audit.

## 1. Decision

Wayang must not invent or maintain a competing provider/model registry. The Basic Agent Builder should eventually offer model discovery and selection from the **Andalus application-facing catalog**.

The ownership split is:

- **Andalus:** federated provider/model catalog, aliases, capability taxonomy, policy, selection/routing and application-level model identity.
- **Execution runtime (AQLI or another provider):** its own local model inventory, artifact lifecycle, load/readiness state, concrete inference execution and runtime telemetry.
- **Andalus Framework:** engine-neutral provider and catalog contracts used by the runtime composition root.
- **Wayang:** authoring UI and persisted agent intent; it consumes a stable, authenticated Andalus API. It does not discover provider SDKs or query runtime-local databases directly.

AQLI's `GET /v1/models` is useful for AQLI's runtime-local inventory. It is not, by itself, the cross-provider catalog that Wayang should present as the application model catalog.

## 2. Existing contracts verified in source

The Andalus Framework currently provides:

- `tech.kayys.andalus.inference.catalog.ModelDescriptor`: immutable provider/model identity (`providerId`, `modelId`), optional display name and revision, explicitly declared capabilities, optional limits/features and metadata provenance.
- `ModelCatalogSnapshot`: immutable, deterministic snapshot indexed by the composite `(providerId, modelId)` identity. Duplicate IDs across providers remain distinct; ID-only lookup can return multiple matches.
- `ModelDescriptorSource`: optional discovery SPI. It is a source seam, not a completed runtime catalog API. The runtime composition root owns discovery, timeout/retry, freshness, trust policy, atomic publication and last-known-good behavior.

The AQLI API exposes `GET /v1/models` and model details/capability routes for AQLI-hosted models. The AQLI/Andalus architecture explicitly reserves the federated application-facing catalog and cross-provider routing to Andalus.

The Wayang Agent Builder currently edits a legacy string field named `model`. The inspected Wayang Studio `ApiClient` is a generic HTTP wrapper; the inspected Agent Builder wiring does not currently provide a model-catalog loader. Therefore a catalog-backed picker cannot yet be wired safely from the verified Wayang surface.

## 3. Required Andalus API contract before UI implementation

The runtime must expose a stable application-facing read API (REST or another supported transport) backed by its composed catalog snapshot. The UI must not import Framework implementation classes.

At minimum, a list response needs:

| Field | Requirement |
|---|---|
| `providerId` | Stable provider identity; required |
| `modelId` | Exact provider-local model identity; required |
| `displayName` | Optional human-readable label; never used as identity |
| `revision` | Optional immutable revision/version |
| `capabilities` | Explicitly declared capability identifiers; empty means none declared |
| `limits` | Optional context/output limits; unknown stays unknown |
| `features` | Optional streaming/structured-output support; unknown stays unknown |
| `provenance` | Source and observation metadata sufficient to explain where declarations came from |
| `catalogGeneration` / `capturedAt` | Snapshot identity and freshness information |

The API must also define:

- Tenant/principal authorization and provider visibility filtering.
- Pagination, filtering and deterministic ordering for large catalogs.
- A typed error envelope for unavailable/partial discovery; do not disguise discovery failure as an empty catalog.
- Staleness/last-known-good semantics and how the UI can communicate stale metadata.
- Whether a provider/model is merely registered, currently reachable, runtime-ready, or runnable. These are distinct states and must not be collapsed into one `available` boolean.
- Safe metadata only. Credentials, secret values and internal endpoint credentials must never be returned to Studio.

A model descriptor snapshot is not a health check. If the UI is to display runtime readiness, the API must expose a separately sourced, timestamped readiness signal with explicit unknown/degraded/unavailable states.

## 4. Persisted agent selection and compatibility

Do not encode a composite identity by concatenating `providerId/modelId` into a single string: provider-local model IDs may contain separators, and shared model IDs across providers are valid.

The future canonical selection should represent provider and model as separate fields, with an optional revision and explicit routing semantics (for example pinned versus preferred/automatic). Exact field names and wire format must be agreed with the Andalus agent-definition/invocation contract before implementation.

Until that contract is available:

- Keep reading and writing the existing `model` string unchanged.
- Do not silently reinterpret existing model IDs or infer a provider from a model-name prefix.
- Do not write a speculative `modelSelection` object that the server may ignore or reject.
- Do not replace a configured model with a default when catalog loading fails.
- Preserve unknown definition keys and keep the Pro JSON editor compatible.

A pinned model is a hard identity constraint. If it cannot be resolved or is unavailable, the runtime must return an actionable structured error; it must not silently substitute another provider/model. Preferred/automatic selection and fallback are separate explicit semantics, governed by Andalus policy.

## 5. Target Studio experience

Once the runtime API and persisted selection contract are implemented:

1. Basic shows a searchable model picker grouped by provider, with display name and exact provider/model identity.
2. Each option displays only verified metadata. Unknown capabilities/limits are labelled unknown, not guessed.
3. The current selection remains visible if the catalog is temporarily unavailable; the UI must not erase or replace it.
4. Empty catalog, discovery failure, stale snapshot and authorization denial have distinct states and retry guidance.
5. Selecting a model updates the canonical draft only after the user confirms the choice. Switching models must not reset persona, tools, skills, memory, guardrails or unknown keys.
6. A separate readiness indicator may appear only when the runtime exposes readiness with source and observation time.
7. Pro shows the exact persisted selection and keeps round-trip parity with Basic.
8. Validate/test remains the authority for whether the complete agent can execute.

The picker is a selection surface, not a provider-connection wizard. Provider credentials and account connections are managed through their owning Andalus/Wayang integration flows and are never embedded in agent JSON.

## 6. Integration sequence and acceptance criteria

1. **Andalus Framework/runtime:** complete catalog discovery composition and publish an authenticated application-facing catalog endpoint backed by `ModelCatalogSnapshot`.
2. **Andalus runtime:** define and test the agent model-selection/invocation wire contract, including pinned/preferred/automatic semantics and structured resolution errors.
3. **Wayang API integration:** add a typed catalog client with pagination, timeout, cancellation, auth/tenant context and error mapping; no direct provider SDK calls.
4. **Wayang schema:** add a backward-compatible canonical selection representation only after the server contract is released; characterize legacy `model` documents and unknown-key preservation.
5. **Wayang Studio:** implement Basic picker, stale/empty/error/loading states and Pro round-trip parity.
6. **Contract tests:** shared model IDs across providers, duplicate composite identity rejection, provider filtering, stale catalog, unavailable provider, unknown metadata, pinned-model rejection and no silent substitution.

Do not mark model selection complete until the catalog endpoint is backed by real runtime discovery and Studio integration tests run against a contract-compatible service. A fake catalog test is useful for UI states but does not prove provider discovery or model execution.

## 7. Boundary diagram

```mermaid
flowchart LR
  subgraph ANDALUS["Andalus application control plane"]
    SOURCES["Provider / runtime descriptor sources"]
    SNAPSHOT["Validated ModelCatalogSnapshot"]
    API["Authenticated model catalog API"]
    POLICY["Model resolution and routing policy"]
    SOURCES --> SNAPSHOT --> API
    API --> POLICY
  end
  subgraph EXEC["Execution runtimes"]
    AQLI["AQLI local inventory / readiness"]
    CLOUD["Cloud provider adapters"]
    OTHER["Other local or remote runtimes"]
  end
  AQLI --> SOURCES
  CLOUD --> SOURCES
  OTHER --> SOURCES
  STUDIO["Wayang Basic / Pro"] -->|"catalog query"| API
  STUDIO -->|"agent selection intent"| POLICY
  POLICY -->|"exact resolved invocation"| EXEC
```

The diagram describes the target boundary, not a claim that the complete API and end-to-end integration are already implemented.
