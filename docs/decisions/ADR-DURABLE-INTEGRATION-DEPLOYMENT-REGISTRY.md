# ADR: Durable Integration Deployment Registry

- **Status:** Accepted; API-core contract and JDBC adapter/schema are present on main; this increment wires authenticated reservation/runtime outcome transitions to the REST deployment path. Reconciliation remains incomplete and CI/live PostgreSQL verification is pending
- **Date:** 2026-12-30
- **Decision owners:** Wayang Integration / Runtime maintainers
- **Related:** [Camel production deployment and recovery](../architecture/integration/CAMEL-PRODUCTION-DEPLOYMENT-RECOVERY.md)
- **Roadmap:** [Integrations and EIP](../roadmap/INTEGRATIONS-AND-EIP.md)

## Context

The authenticated deploy endpoint (`POST /api/v1/integrations/deployments`) currently derives tenant identity from `Principals.current()`, canonicalizes the Integration IR server-side, and delegates to the engine-neutral Integration Runtime SPI. The Camel Core adapter keeps deployment receipts and active identity in process memory. A restart loses that state, and independent API replicas do not share it.

Wayang already has a generic deployment lifecycle subsystem in `wayang-deployment` with a transactional JDBC ledger, event history, optimistic version checks, reconciliation work stores, and fencing. It models installation/activation of a release against a deployment target. Integration runtime deployments have a different identity and payload: tenant, integration ID, integration version, canonical definition digest, selected runtime provider, and runtime-owned deployment ID. Reusing the generic ledger without an explicit mapping would overload `targetId` / `releaseId` and leave the immutable Integration IR identity and digest implicit.

## Decision

Introduce a **domain-specific Integration Deployment Store contract** at the API/application boundary and implement its durable adapter in the existing `wayang-store-jdbc` module. This is a specialized registry, not a second general deployment engine.

The store must retain at least:
- tenant ID (always derived from the authenticated principal at the service boundary);
- integration ID, version, schema version, and canonical definition SHA-256 digest;
- canonical definition document or an immutable reference to a separately persisted artifact;
- Wayang deployment ID, runtime provider ID, concrete runtime instance ID, and runtime deployment ID;
- lifecycle state, optimistic revision, created/updated timestamps, and failure/reconciliation metadata.

The database must enforce tenant-scoped identity and concurrency, not rely on application-level check-then-insert:
- unique `(tenant_id, integration_id, integration_version)` for an immutable published integration version;
- unique `(tenant_id, deployment_id)`;
- atomic reservation and state transitions with optimistic revision/fencing;
- same identity + same digest, schema version, canonical document, and runtime provider is an idempotent replay; any mismatch in those immutable deployment attributes is a conflict;
- tenant-scoped lookup is mandatory for every read or mutation exposed by REST.

## Lifecycle and failure semantics

The durable store and Camel runtime cannot participate in one atomic transaction. Therefore the implementation must not claim exactly-once execution. It must model the side-effect boundary explicitly (for example, `RESERVED`, `DEPLOYING`, `ACTIVE`, `FAILED`, `UNKNOWN`, `STOPPING`, `STOPPED`) and retain enough information for reconciliation.

A deployment request must reserve its tenant-scoped identity before invoking the runtime. Concurrent requests must be arbitrated by the database. Runtime calls must remain idempotent for the same integration identity and digest where the provider supports it. If a process crashes after runtime acceptance but before durable completion, the record must be recoverable/reconcilable; it must never be silently reported as a confirmed active deployment based solely on stale database state.

For the current in-process Camel provider, a process restart means the old runtime routes no longer exist. Startup reconciliation must distinguish this from a durable remote runtime that may still be running. The durable registry is the source of deployment ownership and audit history; the runtime remains the source of observed execution state.

## Boundaries

- Keep the Integration Runtime SPI engine-neutral; do not add JDBC, SQL, Quarkus, Camel, or Numu types to it.
- Keep authentication at the API service boundary. Tenant identity comes from the authenticated `Principal`, never from request JSON or a caller-selected header.
- Use the existing JDBC module, DataSource configuration, and schema bootstrap conventions; do not introduce a parallel migration framework or a second generic deployment engine.
- Keep the existing `wayang-deployment` lifecycle subsystem intact for release/target deployment orchestration. Reuse it only if a future neutral abstraction can represent Integration IR identity and content digest without semantic overloading.
- Do not expose status, undeploy, list, or invocation endpoints until tenant-scoped ownership lookup and state transitions are enforced.
- Never expose CamelContext, endpoint URIs, producer/template handles, or generic message-send APIs.

## Implementation sequence

1. [x] Add the API-core store contract, immutable record/state types, and in-memory reference implementation with contract tests. The in-memory implementation is single-process only and is not a production persistence adapter.
2. [x] Add the JDBC implementation and idempotent schema bootstrap in `wayang-store-jdbc`; tests cover uniqueness, transaction rollback, tenant isolation, optimistic concurrency, and same/different digest replay. PostgreSQL integration execution remains environment-dependent and must be verified against a live database.
3. [x] Wire the existing `DurableIntegrationDeploymentService` into the authenticated REST endpoint and configured store. Development/test retains the `wayang.store=memory` default; the Quarkus `prod` profile defaults to `wayang.store=jdbc` and initializes only this ledger schema. Production must provide a PostgreSQL datasource; startup must fail rather than silently falling back to volatile in-memory deployment ownership. Runtime receipt states are persisted accurately, including asynchronous `DEPLOYING` and explicit `FAILED` results.
4. [x] Add conservative startup invalidation: atomically move pre-start `RESERVED`, `DEPLOYING`, `ACTIVE`, and `STOPPING` records to `UNKNOWN`, preserving runtime deployment IDs and revision history. Provider-specific status/reattachment reconciliation remains open; no automatic redeploy is performed.
5. [ ] Persist the concrete runtime instance identity before invoking the provider; reject identity changes and keep legacy records without an instance ID unreconciled.
6. [ ] Add provider-aware read-only inspection using exact provider + runtime-instance + runtime-deployment identity; only then define safe state reconciliation.
7. [ ] Only then add tenant-scoped list/status/undeploy APIs and HTTP-level authorization tests.

## Startup reconciliation safety boundary

The REST process performs one atomic store operation at startup. Rows in `RESERVED`, `DEPLOYING`, `ACTIVE`, or `STOPPING` whose last update predates this process start are moved to `UNKNOWN`, with revision increment and a restart reason. The strict timestamp cutoff excludes rows created or advanced after this process began; JDBC performs one conditional SQL update so concurrent instances do not overwrite each other. This is conservative invalidation, not provider-state discovery: it does not prove a remote runtime stopped and does not restore Camel routes. A later provider capability must explicitly support status lookup/reattachment before `UNKNOWN` can be resolved automatically. No integration is redeployed during startup.

## Consequences

This preserves the existing engine-neutral runtime boundary and JDBC infrastructure while giving Integration IR deployments a first-class durable identity. It does not make Camel routes durable across process restart and does not provide distributed execution by itself. Recovery and cross-replica guarantees depend on the selected runtime provider's capabilities and the reconciliation implementation.


## Implementation update: durable orchestration boundary

The API-core module contains `DurableIntegrationDeploymentService`, an engine-neutral orchestration service that accepts the existing `IntegrationDeploymentStore` contract and an explicitly selected runtime-provider ID. This increment wires it into `IntegrationResource` and provides a configured store producer: the existing in-memory default is preserved, while `wayang.store=jdbc` selects the PostgreSQL adapter and initializes the integration deployment ledger schema. The service performs principal permission and tenant checks before accessing the store or resolving the runtime, reserves the immutable tenant/integration/version identity, and persists `DEPLOYING` before invoking the runtime.

A matching already-`ACTIVE` reservation returns the persisted runtime deployment receipt without invoking the runtime again. Identical reservations in unresolved/non-active states are rejected rather than replayed blindly. Runtime exceptions or mismatched receipts are treated as uncertain side effects and transition the record to `UNKNOWN`; explicit runtime receipt statuses are persisted as `ACTIVE`, `DEPLOYING`, `FAILED`, or `UNKNOWN` with the runtime deployment ID where available. Asynchronous `DEPLOYING -> DEPLOYING` checkpoints persist accepted runtime identity without claiming the deployment is active.

Provider-specific runtime status/reattachment reconciliation and status, undeploy, list, and invocation endpoints are not included in this increment. The in-memory profile is single-process only and intended for development/test or explicitly selected embedded use. The production profile defaults to `wayang.store=jdbc` and requires a configured PostgreSQL datasource; operators may explicitly override this only when they accept volatile, single-process deployment ownership. The database/runtime transaction gap remains; this is not an exactly-once guarantee.


## Provider inspection contract — 2026-12-30

The Integration Runtime SPI now has an explicit inspection result with three meanings: `PRESENT` (the provider recognizes the identifier and returns its observed lifecycle state), `NOT_FOUND` (the provider supports inspection and does not recognize the identifier within its owned scope), and `UNSUPPORTED` (the provider cannot make that determination). The default implementation is `UNSUPPORTED`; an empty legacy `status(String)` result is not silently reinterpreted as proof of absence.

The Camel Core provider advertises `lifecycle:inspect` and reports entries from its process-local deployment registry. A newly created Camel Core runtime reports an identifier from a previous runtime instance as `NOT_FOUND`; it does not reattach or recreate routes. This is authoritative only for that in-process Camel runtime instance. It does not establish whether an independently running remote provider has stopped, and it is not a tenant authorization boundary.

No durable `UNKNOWN` record is automatically resolved by this change. A later reconciliation service must first verify the stored provider ID, concrete runtime instance ID, and runtime deployment ID against the selected runtime, then apply explicit provider-specific rules. A provider returning `UNSUPPORTED` or an ambiguous result must leave the durable record `UNKNOWN`. No status or undeploy REST endpoint is added here.


## Concrete runtime instance identity — 2026-12-30

The runtime SPI descriptor distinguishes the configured logical `runtimeId` from a concrete `instanceId`. The compatibility constructor creates a unique process-local instance ID; providers may supply a stronger provider-owned value through the canonical constructor. A provider must retain one descriptor/instance ID for the lifetime of the runtime object rather than generating a new identity on each descriptor read.

The durable deployment record now stores nullable `runtime_instance_id` separately from `runtime_provider_id` and `runtime_deployment_id`. The deployment service resolves the runtime after authorization and reservation, reads its concrete instance ID, and persists that identity in the initial `RESERVED -> DEPLOYING` transition before invoking the runtime side effect. Store implementations reject attempts to bind an instance after initial deployment or change an already-bound instance. Startup invalidation preserves this field.

The JDBC schema adds the nullable column and an idempotent `ALTER TABLE ... ADD COLUMN IF NOT EXISTS` for existing installations. Existing rows are intentionally left null: the migration cannot infer which runtime instance accepted a historical deployment. Such rows must remain ineligible for automatic provider reconciliation until an explicit operator/provider recovery path establishes ownership. The compatibility record constructor likewise leaves the instance ID null.

This is an ownership prerequisite, not reconciliation itself. No provider inspection result changes durable state in this increment; unsupported providers, mismatched runtime instances, and legacy null identities must remain unresolved.


## Provider-aware inspection precondition — 2026-12-31

API-core now provides `ProviderAwareIntegrationDeploymentInspector` as a read-only boundary for durable records in `UNKNOWN`. The caller must obtain the record through a tenant-scoped store lookup and supply the runtime selected for the persisted provider. The inspector checks, in order, that the record is unresolved, the selected provider ID exactly matches the persisted provider ID, the record has both a concrete runtime instance ID and runtime deployment ID, and the selected runtime descriptor exposes the exact persisted instance ID. Only then does it call `inspectDeployment` with the persisted runtime deployment ID.

The result distinguishes provider mismatch, legacy/unbound identity, missing runtime deployment ID, runtime-instance mismatch, provider unavailability, unsupported inspection, authoritative PRESENT, and NOT_FOUND from the exact matched instance. A NOT_FOUND result from a different instance is never requested or accepted. A PRESENT or NOT_FOUND result is only an observation inside the selected provider's declared ownership scope; it is not by itself a durable state transition.

This increment is intentionally read-only: it does not update `UNKNOWN`, auto-redeploy, close a runtime owned by the caller, expose a REST endpoint, or create a tenant authorization boundary. The caller remains responsible for tenant-scoped lookup and selecting the correct provider instance. The next gate is a separately reviewed reconciliation policy that maps only authoritative observations to legal optimistic store transitions and preserves UNKNOWN for unsupported, unavailable, mismatched, ambiguous, or legacy-unbound records.


## Conservative provider-observation reconciliation — 2027-01-02

API-core now provides `IntegrationDeploymentReconciliationService` to apply an explicit, tenant-scoped and optimistic policy to durable `UNKNOWN` records. It first loads the record with `findByDeploymentId(tenantId, deploymentId)`, then delegates identity verification and provider inspection to `ProviderAwareIntegrationDeploymentInspector`. The selected provider must equal the persisted provider ID, and the selected runtime's concrete instance ID and the runtime deployment ID must match the stored ownership tuple before inspection is invoked.

For an exact matched instance, `NOT_FOUND` maps to `STOPPED`. A `PRESENT` observation maps only the explicit runtime lifecycle states `DEPLOYING`, `ACTIVE`, `STOPPING`, and `STOPPED` to their corresponding durable states. Provider-reported `FAILED` remains `UNKNOWN` because the current inspection contract does not carry a trustworthy failure reason required by the durable `FAILED` invariant. Provider-reported `UNKNOWN`, unsupported, unavailable, mismatched, legacy-unbound, and missing-identity observations also remain `UNKNOWN`.

The transition uses the revision read before the provider call. If a concurrent writer advances the record while inspection is in flight, the optimistic transition fails and this service returns a concurrency outcome; it does not reload and retry against the newer state. Tenant-scoped lookup intentionally makes a foreign tenant's deployment indistinguishable from a missing deployment.

This policy does not add a REST endpoint, automatic redeployment, provider reattachment, cross-replica coordination, or exactly-once semantics. It is a local service boundary; runtime selection and caller authentication remain responsibilities of the authenticated API layer. The policy and focused regression tests are authored; Maven and CI execution must be verified separately.


## Tenant-scoped status read endpoint — 2027-01-02

The first management read operation is a deliberately narrow `GET /api/v1/integrations/deployments/{deploymentId}`. It requires the authenticated principal to hold `INTEGRATION_READ` before the store is accessed, and it resolves the record only through `findByDeploymentId(principal.tenantId(), deploymentId)`. A foreign tenant's ID is indistinguishable from a missing deployment.

The response is a dedicated projection containing only the deployment ID, integration ID/version, schema version, lifecycle state, optimistic revision and timestamps. It does not serialize the durable record and therefore does not expose canonical definition JSON, tenant identifiers, content digests, runtime provider/instance IDs, provider deployment IDs or failure details. The endpoint neither resolves nor inspects a runtime and performs no state transition. VIEWER, OPERATOR, DESIGNER and ADMIN roles receive the read permission; deployments still require the separate `INTEGRATION_DEPLOY` permission.

This is a read-only persisted snapshot, not live provider status and not reconciliation. List, reconcile, undeploy, invocation and runtime-control endpoints remain gated on further lifecycle and ownership verification. Focused REST tests are authored; Maven/CI verification is pending.


## Explicit authenticated reconciliation operation — 2027-01-02

The REST API exposes an explicit `POST /api/v1/integrations/deployments/{deploymentId}/reconcile` operation guarded by the distinct `INTEGRATION_RECONCILE` permission. The permission is not implied by ordinary deployment read or deploy permissions; the tenant ADMIN role includes it through its all-permissions grant. Hosts using explicit JWT/Numu grants must grant this capability deliberately.

The operation obtains the tenant only from the authenticated principal, validates the deployment identifier, and delegates to the existing API-core reconciliation policy. The service performs tenant-scoped lookup before runtime resolution and only inspects records in `UNKNOWN`. Provider identity, concrete runtime instance identity and runtime deployment identity must match before provider inspection. Optimistic revision checks prevent stale observations from overwriting concurrent state changes.

The HTTP response is a narrow outcome projection with no runtime handles, provider IDs, tenant IDs, canonical definition or failure details. Successful exact-instance observations return 200; tenant-scoped absence returns 404; unresolved ownership/state conflicts return 409; unavailable or unsupported provider inspection returns 503. The operation does not redeploy, reattach, undeploy, invoke routes, or run automatically on GET. Unsupported, mismatched, legacy-unbound, failed and ambiguous provider observations remain `UNKNOWN`.

Focused REST tests cover authorized exact-instance reconciliation, permission denial, tenant isolation and runtime-instance mismatch. Maven/CI verification remains pending.
