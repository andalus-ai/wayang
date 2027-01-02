# ADR: Integration Runtime Ownership Leases and Fencing

- **Status:** Proposed; design gate only. No lease store, lease acquisition, runtime takeover, or multi-replica recovery is enabled by this ADR.
- **Date:** 2027-01-02
- **Decision owners:** Wayang Integration / Runtime maintainers
- **Related:** [Durable Integration Deployment Registry](ADR-DURABLE-INTEGRATION-DEPLOYMENT-REGISTRY.md), [Camel Core production deployment and recovery](../architecture/integration/CAMEL-PRODUCTION-DEPLOYMENT-RECOVERY.md)

## Context

Wayang persists tenant-scoped Integration deployment records and concrete runtime instance IDs. It also has optimistic deployment-record revisions, exact-instance provider inspection, explicit privileged reconciliation, and a separate generic deployment lifecycle reconciliation worker with expiring work claims and opaque claim tokens.

Those mechanisms solve different problems:

- A deployment-record revision prevents a stale writer from overwriting a newer record.
- A reconciliation work claim prevents two workers from owning the same queued work item at once.
- A runtime ownership lease would coordinate which process may control a logical runtime scope.
- A fencing token lets a provider or downstream side-effect boundary reject operations from an owner whose lease has been superseded.

The existing work-claim table is not a runtime ownership registry. Reusing it would conflate queued work ownership with long-lived runtime ownership. Conversely, adding a second generic deployment engine or serializing CamelContext would be unnecessary and unsafe.

The present Camel Core adapter is process-local. Its routes and active-deployment registry do not survive restart. A database lease alone cannot stop an isolated old process from continuing to execute an already-installed route or issuing an external side effect.

## Decision

Design a small, Integration-specific runtime ownership lease contract in the existing API/application and JDBC boundaries. Do not implement automatic takeover or multi-replica recovery until provider-side fencing is demonstrably enforceable.

### Lease identity

A lease is acquired for a stable **runtime scope**, not for a generated process instance:

- runtime provider ID;
- stable logical runtime ID or provider-owned scope ID.

The lease owner is a concrete runtime instance ID plus a host/process identity. A new process instance must not silently inherit the previous instance's lease merely because it uses the same logical runtime ID.

The lease record must include:
- stable lease/scope key and provider identity;
- current owner runtime instance ID and host/process identity;
- monotonically increasing fencing token;
- lease expiry and last successful renewal timestamps;
- optimistic revision and audit timestamps.

Tenant identity remains on Integration deployment records and authorization requests. Runtime-scope ownership is not a substitute for tenant authorization.

### Acquisition, renewal and release

- Acquisition is atomic in the durable store. At most one unexpired owner may hold a scope.
- Every successful ownership grant or takeover advances a monotonic fencing token. Tokens must never be reused after release, expiry, database restore or owner restart.
- Renewal is conditional on exact owner identity, token and unexpired lease. A stale owner cannot renew after takeover.
- Release is conditional on exact owner identity and token; it cannot release a successor's lease.
- Lease time decisions use database time for JDBC coordination, not unsynchronized host clocks.
- Expiry means only that a new owner may attempt a fenced claim. It does not prove that the previous process stopped or that its routes and side effects are quiescent.
- A failed renewal moves the local runtime into a fail-closed state: reject new deployment/control operations and begin provider-specific quiescence. Do not report the runtime healthy merely because its local CamelContext is running.

### Fencing is mandatory for takeover

The current owner must present the fencing token on every operation that can change runtime ownership or cause externally visible side effects. The selected provider or the authoritative downstream resource must reject tokens older than the latest accepted token.

A database compare-and-set on the lease row is not sufficient: it cannot revoke a route already running in another process. A provider that cannot enforce fencing at its side-effect boundary is **not eligible for automatic takeover**.

For the current process-local Camel Core adapter:
- keep it single-owner / single-process;
- do not treat a lease expiry as proof that the old Camel runtime has stopped;
- do not automatically restore, duplicate or replace routes on another replica;
- require explicit operator recovery or a future provider-specific quiescence proof before changing ownership.

Remote providers may opt in only after they expose a provider-owned stable scope, durable monotonic fencing, lease-aware deployment/control operations, and authoritative status inspection for the exact owner/token.

### Relationship to Integration deployment records

Keep the existing Integration Deployment Store and lifecycle state machine. Do not overload its optimistic `revision` as a lease fencing token.

Before a deployment side effect, the authenticated orchestration service must:
1. authorize the principal and tenant;
2. resolve the configured trusted provider and stable runtime scope;
3. obtain a valid lease and fencing token for that scope;
4. persist the exact owner instance and fencing token associated with the deployment attempt;
5. pass the token to a provider that explicitly advertises and enforces fencing;
6. verify the lease is still valid at the provider's side-effect boundary;
7. persist the runtime receipt using the existing optimistic revision rules.

The durable deployment record must distinguish:
- logical provider/runtime scope;
- concrete runtime instance;
- lease fencing token;
- provider runtime deployment ID.

Legacy records without sufficient ownership evidence remain unresolved. Migration must not infer owner or fencing token for old rows.

### Failure and recovery semantics

- Lease-store unavailable: fail closed for new control/deployment operations; do not invent local ownership.
- Lease renewal timeout or uncertain result: treat ownership as uncertain; do not continue accepting new work.
- Expired lease without provider fencing: do not take over automatically.
- Stale fencing token rejected by provider: record a bounded, redacted ownership conflict and leave deployment state unresolved until authoritative inspection.
- Provider unavailable or inspection unsupported: preserve `UNKNOWN`.
- Concurrent deployment-record revision change: preserve the existing no-retry/no-overwrite behavior.
- No exactly-once, broker acknowledgement, message replay or in-flight exchange durability guarantee follows from leases alone.

## Implementation gates

1. [ ] Inventory existing `wayang-deployment` reconciliation claim/fencing behavior and explicitly keep its work-claim semantics separate.
2. [ ] Add an Integration-specific lease contract with atomic acquire, renew, release and read operations; define deterministic in-memory contract tests.
3. [ ] Add a PostgreSQL implementation using database time, conditional updates and a monotonic fencing counter; test concurrent acquisition, renewal races, expiry takeover and stale release.
4. [ ] Extend runtime capability metadata to declare whether a provider enforces fencing and identify its stable runtime scope.
5. [ ] Persist lease scope, owner instance and fencing token on deployment attempts without repurposing the deployment record revision.
6. [ ] Add provider conformance tests proving stale-token rejection at the actual side-effect boundary.
7. [ ] Add renewal-loss, partition, process-crash and takeover tests with a real provider or faithful multi-process test harness.
8. [ ] Only then enable lease-based takeover for providers that pass all gates. Keep Camel Core process-local and non-takeover-capable until it can prove safe quiescence/fencing.

## Consequences

This design prevents a false HA claim. It provides a path to multi-replica coordination without making Camel a distributed runtime or coupling the engine-neutral Integration SPI to JDBC. It intentionally delays automatic takeover until the provider can reject stale owners where side effects occur.
