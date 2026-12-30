# ADR: Durable Integration Deployment Registry

- **Status:** Accepted; API-core contract, in-memory reference implementation, and JDBC adapter/schema are merged; a store-aware orchestration service is implemented but REST/JDBC wiring and startup reconciliation remain incomplete
- **Date:** 2026-12-30
- **Decision owners:** Wayang Integration / Runtime maintainers

## Context

The authenticated deploy endpoint (`POST /api/v1/integrations/deployments`) currently derives tenant identity from `Principals.current()`, canonicalizes the Integration IR server-side, and delegates to the engine-neutral Integration Runtime SPI. The Camel Core adapter keeps deployment receipts and active identity in process memory. A restart loses that state, and independent API replicas do not share it.

Wayang already has a generic deployment lifecycle subsystem in `wayang-deployment` with a transactional JDBC ledger, event history, optimistic version checks, reconciliation work stores, and fencing. It models installation/activation of a release against a deployment target. Integration runtime deployments have a different identity and payload: tenant, integration ID, integration version, canonical definition digest, selected runtime provider, and runtime-owned deployment ID. Reusing the generic ledger without an explicit mapping would overload `targetId` / `releaseId` and leave the immutable Integration IR identity and digest implicit.

## Decision

Introduce a **domain-specific Integration Deployment Store contract** at the API/application boundary and implement its durable adapter in the existing `wayang-store-jdbc` module. This is a specialized registry, not a second general deployment engine.

The store must retain at least:
- tenant ID (always derived from the authenticated principal at the service boundary);
- integration ID, version, schema version, and canonical definition SHA-256 digest;
- canonical definition document or an immutable reference to a separately persisted artifact;
- Wayang deployment ID and runtime provider/runtime deployment identity;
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
2. [ ] Add a JDBC implementation and idempotent schema bootstrap in `wayang-store-jdbc`; test uniqueness, transaction rollback, tenant isolation, optimistic concurrency, and same/different digest replay. The current implementation adds the PostgreSQL table, schema bootstrap registration, transaction-backed reservation/transitions, and environment-gated PostgreSQL integration tests; execution against a live database remains environment-dependent.
3. Integrate reservation/completion/failure transitions into the authenticated deployment service and REST endpoint.
4. Add startup/runtime reconciliation for stale `DEPLOYING` / `ACTIVE` records, distinguishing in-process Camel from remote providers.
5. Only then add tenant-scoped list/status/undeploy APIs and HTTP-level authorization tests.

## Consequences

This preserves the existing engine-neutral runtime boundary and JDBC infrastructure while giving Integration IR deployments a first-class durable identity. It does not make Camel routes durable across process restart and does not provide distributed execution by itself. Recovery and cross-replica guarantees depend on the selected runtime provider's capabilities and the reconciliation implementation.


## Implementation update: durable orchestration boundary

The API-core module now contains `DurableIntegrationDeploymentService`, an engine-neutral orchestration service that accepts the existing `IntegrationDeploymentStore` contract and an explicitly selected runtime-provider ID. It performs principal permission and tenant checks before accessing the store or resolving the runtime, reserves the immutable tenant/integration/version identity, and persists `DEPLOYING` before invoking the runtime.

A matching already-`ACTIVE` reservation returns the persisted runtime deployment receipt without invoking the runtime again. Identical reservations in unresolved/non-active states are rejected rather than replayed blindly. Runtime exceptions or mismatched receipts are treated as uncertain side effects and transition the record to `UNKNOWN`; this avoids claiming that an engine-side effect definitely did not occur. A successful receipt is persisted as `ACTIVE` with its runtime deployment ID.

This service is not yet wired into the REST resource or a production CDI-managed JDBC store. The current REST endpoint remains on its existing service path until that wiring is completed. Startup reconciliation and status, undeploy, list, and invocation endpoints are not included. The database/runtime transaction gap remains; this is not an exactly-once guarantee.
