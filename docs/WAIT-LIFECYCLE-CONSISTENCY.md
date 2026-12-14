# Wait lifecycle consistency

This document records the required lifecycle contract for native waits before adding cross-instance completion or recovery behavior.

## Current implementation

`NativeWaits.complete` and `cancel` read the pending ticket from `WaitRegistry` and the continuation from `WaitContexts`. They signal Gamelan and then call `forget`, which removes the ticket first and the context second. This ordering correctly retains both records when the engine signal throws.

It is not, however, an atomic lifecycle:

- Ticket and context reads are separate, so another worker can observe the same pair.
- There is no durable claim/lease around completion. Two application instances can both resume the same continuation and signal the engine.
- Ticket removal and context removal are separate commits. A crash between them leaves an orphan context.
- A process can crash after Gamelan accepts a signal but before either record is removed. Recovery must be able to retry without producing a second node completion or failure.
- `JdbcWaitRegistry` and `JdbcWaitContexts` using the same `DataSource` does not make their separate public operations one transaction.

Do not interpret a successful single-process restart test as proof of concurrent multi-instance completion safety.

## Required lifecycle

A wait is one logical record, even while the current compatibility API exposes ticket and context separately.

Minimum states:

- `WAITING`: ticket and continuation are durably available.
- `COMPLETING`: one worker owns a time-bounded completion lease and a stable signal identifier.
- `COMPLETED`: the engine accepted the completion/failure signal and cleanup is complete.

The decision (complete, fail, or discard) and its payload are immutable once claimed. A failed signal attempt may return to a retryable state after lease expiry; it must not create a new signal identity.

## Required store port

Introduce a lifecycle-level persistence port rather than coordinating independent calls from `NativeWaits`. Its minimum operations should be atomic and conditional:

1. `claim(token, owner, now, leaseUntil)`: atomically claim a WAITING record or reclaim an expired COMPLETING lease; return the immutable ticket/context and stable signal ID. Only one live owner succeeds.
2. `releaseForRetry(token, owner)`: return the owned claim to a retryable state only when signaling definitely failed before acceptance. A lease timeout also permits recovery.
3. `acknowledge(token, owner, signalId)`: atomically mark the signal accepted and remove or archive ticket/context data. Repeated acknowledgement is harmless.
4. `findRecoverable(now, limit)`: return expired claims and accepted-but-not-cleaned records for reconciliation.

The JDBC implementation must perform the claim and lifecycle transition in one database transaction. The ticket, continuation, lease, and signal identity must be in a shared persistence boundary. Do not claim atomicity merely because two stores share a connection pool.

For the file profile, persist the equivalent state in one atomic file replacement. File mode remains single-process/single-host; it must not be advertised as a distributed lease.

## Signaling contract

- Derive a stable signal ID from the wait token and lifecycle generation; do not generate a new ID for every retry.
- Gamelan signaling must be idempotent for that ID, including after a worker restart. If the engine API cannot deduplicate by signal ID, add an adapter-side durable inbox/receipt or extend the engine contract before claiming exactly-once effects.
- A timeout is an unknown outcome, not proof that the engine rejected the signal. Retry with the same signal ID.
- Never delete the continuation before the engine has durably accepted the signal.
- Acknowledgement and cleanup must be safe to repeat.

## Recovery and reconciliation

A bounded worker should scan expired claims and accepted-but-not-cleaned records. It must:

- reclaim only expired leases;
- resend with the same signal ID;
- acknowledge only after a positive engine receipt or an idempotent query confirms acceptance;
- retain records and emit an operational error when the outcome cannot be established;
- avoid TTL deletion of live waits or unconfirmed signals.

Orphan detection should distinguish a missing ticket from a missing context. Neither case should be silently repaired by inventing a new continuation. Quarantine the record and expose diagnostics with token redaction.

## Compatibility and migration

Keep `WaitRegistry` and `WaitContexts` as compatibility/read ports while existing callers migrate. New native-wait creation and completion should use the lifecycle port as one unit. The JDBC schema migration must preserve existing pending rows and must not silently drop waits. A startup migration/reconciliation step should detect legacy ticket/context pairs before enabling the new path.

Tenant identity must be part of the persisted lifecycle record and every lookup/claim/acknowledgement boundary in multi-tenant deployments. Opaque tokens are identifiers, not authorization. The current context table's token-only key is not sufficient as a tenant authorization boundary.

## Acceptance tests

- Two store instances race to claim one token: exactly one wins.
- A lease expires after worker death: another instance reclaims it with the same signal ID.
- Signal accepted, process crashes before acknowledgement: retry does not complete/fail the node twice.
- Signal times out with unknown outcome: retry uses the same ID and retains data.
- Crash between legacy ticket/context cleanup operations is recoverable.
- Missing ticket and missing context are surfaced as distinct quarantined states.
- Concurrent complete, cancel, and discard have one terminal winner.
- Tenant A cannot claim, inspect, or acknowledge tenant B's wait.
- Restart tests cover both file mode and shared JDBC mode; multi-instance tests use separate store instances against the same database.

## Scope boundary

This is a persistence and orchestration contract, not an implementation claim. The current `ManagerWaitSignaller` describes duplicate node signals as harmless, but that is not a durable receipt/deduplication protocol. Implementing the lifecycle port safely requires confirming Gamelan's signal persistence and idempotency semantics first. Until then, native waits should be described as restart-recoverable in the tested single-process profile, not as safe for concurrent completion across multiple instances.
