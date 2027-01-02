# Camel Core production deployment and recovery

**Status:** operational contract for the current in-process Camel Core adapter. Graceful process shutdown is not durable deployment recovery.

## Current guarantees

- Camel stops route consumers and waits for in-flight exchanges up to a configured timeout before forcing shutdown.
- Configure the non-secret property `runtime.shutdown-timeout-seconds`; default 45 seconds, accepted range 1–300 seconds.
- Deployment receipts, route IDs, active-deployment indexes and lifecycle status remain process-local.
- A process restart does not restore deployments. Graceful shutdown is not a durable message acknowledgement or replay guarantee.
- No cluster coordination, exactly-once delivery, durable in-flight exchange recovery or automatic crash replay is promised.

## Runtime configuration

```properties
runtime.id=camel-core-primary
runtime.shutdown-timeout-seconds=45
```

Unknown properties are rejected. The hosting application must map trusted runtime configuration into `RuntimeConfiguration`; never pass workflow/artifact properties directly.

## Durable deployment ledger and startup recovery

The API layer already provides a tenant-scoped durable deployment service and store. The PostgreSQL adapter is `JdbcIntegrationDeploymentStore` in `wayang-store-jdbc`; select `wayang.store=jdbc` to persist canonical Integration IR, its SHA-256 digest, tenant ownership, runtime provider/instance/deployment IDs and revisioned lifecycle state. The default `memory` store is process-local and is not suitable for restart recovery.

The Camel runtime route IDs and active-deployment indexes remain process-local. A process restart does not restore Camel routes by itself. The startup reconciler conservatively marks old process-bound records `UNKNOWN`; it does not redeploy them. Its current global update cannot distinguish an old process from another healthy replica, so it is disabled by default. For a guaranteed single-replica deployment only, explicitly set `wayang.integration.recovery.single-instance=true`. Never enable this setting for a multi-replica deployment. Runtime-instance leases, expiry detection and fencing are required before multi-replica automatic recovery.

## Container termination

Set the orchestrator termination grace period longer than the Camel shutdown timeout, leaving time for application hooks and JVM teardown. For the default 45-second timeout, use at least 60 seconds:

```yaml
spec:
  template:
    spec:
      terminationGracePeriodSeconds: 60
```

Liveness should represent a stuck/dead process; readiness should represent whether this instance may accept new work. A temporarily unavailable downstream broker should not automatically trigger liveness restarts. Route dependencies should not take down unrelated integrations unless the hosting deployment defines them as one readiness unit.

## Recovery contract required before production HA

Durable recovery is a separate increment. It requires a host-owned deployment repository with atomic versioned records and tenant-scoped ownership, not a serialized CamelContext. Persist canonical Integration IR bytes and digest; tenant, integration ID, version, deployment ID and runtime ownership; desired state and lifecycle revision; compiler/runtime compatibility version; idempotency key and audit correlation.

Startup recovery must load only records owned by the authenticated runtime/tenant boundary, revalidate canonical bytes and digest, re-run the allowlisted compiler, and activate only desired-active deployments. Optimistic versioning/fencing must prevent replica races. Failed restore remains visible as FAILED/DEGRADED and must not discard durable desired state.

The current `IntegrationRuntime` API has no trusted tenant identity or durable store contract. Do not invent a local file store and call it HA. Broker-backed transports also require explicit acknowledgement/offset/transaction boundaries, redelivery policy, idempotency and DLQ persistence tests.

## Operational readiness gates

- [x] Durable tenant-scoped deployment repository and optimistic lifecycle revisions (`JdbcIntegrationDeploymentStore`; select `wayang.store=jdbc`).
- [x] Conservative startup stale-state marking for explicitly configured single-replica deployments.
- [ ] Replica fencing/lease ownership and concurrent activation tests.
- [ ] Authenticated tenant-scoped recovery authorization.
- [ ] Route-level readiness and health reporting in the hosting service.
- [ ] Broker-backed crash/restart tests for each enabled transport.
- [ ] SIGTERM test with an exchange in flight and forced-timeout test.
- [ ] Metrics/alerts for route state, inflight exchanges, failed exchanges and recovery failures.
- [ ] Rolling-upgrade compatibility tests for stored IR and compiler versions.

Until these gates are complete, deploy this adapter as a single-process, process-local runtime and treat restart as loss of in-memory deployment state. Use durable brokers for messages; do not rely on Camel Direct endpoints or in-memory queues for crash recovery.


## Runtime ownership lease and fencing boundary

The Integration deployment ledger's optimistic revision is not a runtime lease. Wayang's generic deployment reconciliation worker also has expiring work claims and opaque ownership tokens, but those claims coordinate queued reconciliation work, not long-lived runtime ownership. Do not reuse that work queue as a runtime lease registry.

The proposed Integration runtime lease is keyed by a stable provider/runtime scope and records the concrete owner instance, expiry, optimistic revision and a monotonically increasing fencing token. Acquisition, renewal and release must be atomic and owner/token conditional. Database time is authoritative for lease expiry.

A lease expiry does not prove that an old process stopped. A provider must enforce fencing at its side-effect boundary and reject stale tokens before automatic takeover is safe. The current process-local Camel Core adapter is not takeover-capable: keep it single-process, fail closed on uncertain lease ownership, and do not duplicate or restore routes on another replica based only on expiry. Remote providers may opt in only after proving stable scope identity, durable fencing, exact-instance inspection and stale-token rejection.

See [ADR: Integration Runtime Ownership Leases and Fencing](../../decisions/ADR-INTEGRATION-RUNTIME-OWNERSHIP-LEASES.md). This is a design gate only; no lease implementation or multi-replica recovery is claimed.
