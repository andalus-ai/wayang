# Agent Package Publication and Garbage-Collection Coordination

> Status: design decision for the next artifact lifecycle implementation increment. This document records a correctness gap discovered after the opt-in GC coordinator was added. It does not enable or authorize automatic deletion.

## Problem

Artifact publication currently spans two independently durable systems:

1. `AgentPackageArtifactStore.put(...)` writes the content-addressed object and the filesystem coordinate index.
2. `AgentPackageArtifactCatalog.register(...)` then registers the coordinate and digest lifecycle in the JDBC catalog.

GC operates on the JDBC digest lifecycle and deletes bytes through the storage adapter. These operations do not share a transaction or a common lock.

A publisher can therefore write bytes while a digest is still unreferenced in the catalog. GC may claim the digest, delete its object, and finalize the catalog lifecycle before the publisher registers the coordinate. A subsequent registration can create a fresh AVAILABLE lifecycle row and coordinate for bytes that no longer exist. If registration overlaps an active GC claim, it may instead fail after the storage layer has already written the object and coordinate index.

The filesystem digest lock only serializes filesystem object writes and deletes. It cannot serialize a JDBC catalog claim against publication, and it does not protect the S3 adapter.

## Decision

Introduce a catalog-coordinated publication reservation before any artifact bytes or coordinate index are written.

The reservation protocol must be implemented in the catalog domain contract and its durable JDBC implementation. Storage adapters remain unaware of catalog lifecycle states and must not attempt to authorize publication or deletion.

### Required publication lifecycle

1. **Reserve** — after verification and before storage, ask the catalog to reserve the immutable package coordinate and digest. The catalog transaction must:
   - serialize on the digest lifecycle row;
   - reject a retired or conflicting package coordinate;
   - reject a digest in GC_CLAIMED or DELETING;
   - establish a durable publication reservation with an opaque fencing token and bounded lease;
   - make the digest ineligible for GC while a live reservation exists.
2. **Store** — write and verify the content-addressed object using the storage adapter. The storage operation remains idempotent for identical digest/coordinate input.
3. **Commit publication** — use the reservation token to atomically publish the coordinate in the catalog, clear the reservation, and transition the digest to normal AVAILABLE lifecycle. A stale, expired, or superseded token must fail closed.
4. **Abort/recover** — on storage or catalog failure, release the reservation when its token is still live. If the publisher crashes, an expired reservation must be reclaimable/recoverable. Recovery must not expose a coordinate unless the object is verified to exist and match the digest.

The catalog is authoritative for coordinate visibility and GC eligibility. The filesystem coordinate index is a storage-local lookup optimization and must never independently establish publication or retention.

### Required GC behavior

- Candidate scans may include only digests with no active publication reservation.
- The authoritative claim transaction must recheck the absence of active reservations while locking the digest lifecycle row.
- Reservation creation and GC claim must serialize on the same durable digest lifecycle row. Exactly one side wins: a publication reservation prevents the claim, or an existing GC claim prevents publication reservation.
- A reservation that expires must not silently become a published coordinate. Recovery must either verify and complete publication or abandon it safely.
- GC must continue to recheck all active coordinate and owner-reference reachability before deletion and finalization.
- A stale publisher token must never revive a digest after a GC claim or deletion has won.

## Why a database transaction cannot span the object-store write

The filesystem and S3-compatible adapters have independent failure and durability boundaries. Holding a JDBC transaction open during a potentially slow object upload is not an acceptable distributed transaction strategy. The reservation is a durable coordination record, not a transaction held open across I/O.

## State model

The digest lifecycle needs to represent publication independently from deletion. The implementation may use a distinct PUBLISHING state plus a reservation token/lease, or a dedicated publication-reservation row locked through the digest lifecycle row. The chosen representation must satisfy the serialization and recovery invariants above.

Do not overload GC_CLAIMED or DELETING for publication. Do not make publication reservations permanent: every reservation must have bounded expiry and deterministic recovery semantics.

## Coordinate and shared-digest invariants

- A package coordinate remains immutable: one package ID/version maps to one digest.
- A digest may be shared by multiple package coordinates.
- One publication reservation must not make a shared digest collectible while any coordinate or owner reference is live.
- Duplicate publication of the same coordinate and digest should be idempotent after verifying that the stored object exists and matches the digest.
- Conflicting publication of the same coordinate with a different digest must fail.
- A failed upload must not leave a visible catalog coordinate.
- A successful object write followed by a process crash must be recoverable without permitting GC to delete the object during the recovery window.

## Required tests before enabling GC

1. Publication reservation wins before GC claim; GC cannot claim until publication is committed or safely abandoned.
2. GC claim wins first; publication reservation is rejected before any storage write.
3. Two concurrent reservations for the same coordinate/digest are idempotent or one receives a deterministic in-progress result.
4. Conflicting digests for one coordinate are rejected.
5. Publisher crash after reservation but before object write; expired reservation is safely abandoned.
6. Publisher crash after object write but before catalog commit; recovery verifies the object and either completes publication or safely removes the orphan under a separate, fenced cleanup path.
7. Expired/stale reservation tokens cannot commit after GC has claimed or deleted the digest.
8. Shared digest with multiple coordinates remains protected until every coordinate is retired and every owner reference is released.
9. Repeat the race tests against JDBC plus filesystem storage, and against the S3-compatible adapter when it participates in GC.
10. Cross-process tests must be used for filesystem OS-lock behavior; multiple store instances in one JVM do not prove cross-process locking.

## Operational guardrail

The existing garbage collector remains explicit/manual and must not be registered with startup, a scheduler, or a background worker until the publication reservation protocol, crash recovery, and adapter-specific deletion tests are implemented and passing. Dry-run remains read-only.


## M1.13.12 — catalog reservation foundation

The JDBC catalog now exposes a bounded publication reservation API:

- `reservePublication(reference, lease)` locks/creates the digest lifecycle row, rejects GC-owned digests and conflicting/retired coordinates, then stores a UUID fencing token and database-time lease before storage I/O.
- `commitPublication(reservation)` locks the same digest row, inserts/verifies the immutable coordinate only while the reservation token is live, and clears the reservation in the same transaction.
- `releasePublication(reservation, diagnostic)` releases only the matching live token and leaves no visible coordinate.
- A newer reservation may replace an expired reservation token. An expired publisher cannot commit after GC has claimed the digest.
- GC candidate scans omit live publication reservations; the authoritative `claimDigest` transaction rechecks the lease under the digest row lock and clears expired reservation metadata when GC wins.

The schema stores publication token/lease fields on the digest lifecycle row. The database clock is authoritative for lease creation and validation.

This increment adds the catalog-side coordination primitive and PostgreSQL integration tests. It does **not** yet change the storage publication service/call sites to use the reservation protocol, does not verify object existence during catalog commit, and does not implement expired-reservation recovery for objects written before a process crash. The legacy `register` API remains for existing catalog workflows. Therefore the publication/GC race is not fully closed for existing storage-first callers, and automatic GC remains disabled.


## M1.13.13 — catalog-coordinated publisher entry point

`AgentPackageArtifactPublisher` is the supported orchestration entry point for publishing an already verifier-produced artifact. It performs:

1. Snapshot the caller's archive and compare its SHA-256 with the opaque `VerifiedArtifact` digest before acquiring a reservation.
2. Reserve the immutable package coordinate and digest in the catalog.
3. Store the verified archive through `AgentPackageArtifactStore`.
4. Read the object back and independently compare its digest and exact bytes with the publication snapshot.
5. Commit the catalog reservation, making the coordinate visible to catalog consumers.
6. On any runtime failure after reservation, attempt a token-fenced release. A release failure is attached as a suppressed exception without masking the original failure.

The publisher defaults to a five-minute reservation lease, configurable up to one hour. The catalog's database clock remains authoritative; the publisher does not assume its local clock can validate a reservation.

The filesystem store may still write its local coordinate index during step 3. That index is not authoritative for catalog visibility or retention. Consumers must resolve published coordinates through the catalog.

This increment adds the orchestration primitive, not automatic migration of every potential caller. Callers that currently invoke `store.put(...)` followed by `catalog.register(...)` must be moved to this publisher before automatic GC can be enabled. The service does not yet renew a reservation during long uploads or recover an expired reservation after process crash. A failed or expired publication may leave an unreferenced object and local coordinate index; those remain inert until a separately fenced recovery/cleanup flow is implemented. Automatic GC remains disabled.


## M1.13.14 — fenced publication reservation renewal

The catalog now exposes `renewPublication(reservation, leaseDuration)`. A successful renewal returns a refreshed reservation with the same fencing token and a later lease deadline. The JDBC implementation locks the digest lifecycle row and uses the database clock to extend only a still-live reservation in `AVAILABLE` state. Expired, superseded, committed, or GC-owned reservations return an empty result; renewal never revives an expired token.

This is a catalog primitive only. The synchronous publisher does not yet run a heartbeat while a potentially long storage operation is in progress. A caller may explicitly renew between bounded stages, but must stop publication when renewal returns empty. Background heartbeat integration requires a separately managed lifecycle/executor and cancellation semantics; it is intentionally not hidden inside the catalog. Expired-reservation recovery remains a separate increment and must reconcile object existence/digest before making any coordinate visible or allowing cleanup. Automatic GC remains disabled.


## M1.13.15 — managed publisher lease heartbeat

AgentPackageArtifactPublisher now has an overload that accepts a runtime-managed ScheduledExecutorService. When supplied, a small PublicationLeaseHeartbeat renews the reservation at one-third of the configured lease duration while the synchronous store write/read-back work is in progress. The refreshed reservation retains the same fencing token and is used for commit. If renewal is rejected or fails, the publisher refuses to commit after storage returns and attempts a token-fenced release.

The publisher cancels only its own scheduled task. It never creates or shuts down an executor, and it does not attempt to interrupt a storage adapter's synchronous I/O. Consequently, a failed renewal can leave an unreferenced object after the in-flight write completes; it cannot make that object catalog-visible. The runtime remains responsible for supplying a managed scheduler with sufficient capacity.

The existing constructors remain source-compatible and do not enable heartbeat renewal. Deployments that need protection for long-running uploads must use the scheduler-taking constructor. Wiring a shared managed scheduler into the production publication service, plus interruption/cancellation support for storage operations, remains follow-up work. Automatic GC remains disabled.


## M1.13.16 — real catalog/store publisher integration contract

A repository-wide source inventory found no production call site that publishes Agent Package archives through `AgentPackageArtifactStore`. `ReleaseConfig` constructs the JDBC catalog for installed-agent dependency resolution; that is a read/resolve path, not an archive publication path. No upload endpoint or production publication service currently exists, so the publisher heartbeat is not yet wired into a running application service. Do not retrofit it into the unrelated release-generation flow.

`JdbcAgentPackageArtifactPublisherTest` now exercises the real `AgentPackageArtifactPublisher` with `JdbcAgentPackageArtifactCatalog` and `FileSystemAgentPackageArtifactStore`: a cryptographically verified archive is reserved, persisted, read back, and made visible through the JDBC catalog. The object bytes use a JUnit temporary directory; the PostgreSQL-backed portion uses `WAYANG_TEST_JDBC_URL` and the normal JDBC schema setup.

This closes an important integration-test gap but does not claim production publication wiring. The next application-level increment should introduce an explicit Agent Package publication use case/API, inject operator-managed trust configuration and persistent storage, and supply the heartbeat scheduler through the application lifecycle. Until then, direct storage-first registration must not be used for new publication flows and automatic GC remains disabled.


## M1.13.17 — verified publication application use case

The neutral `wayang-agent` module now exposes `AgentPackagePublicationService`, the supported application-use-case boundary for accepting a detached signature envelope and archive bytes. It verifies the Ed25519 signature, operator-provided publisher trust, manifest identity, bounded ZIP contents and declared resource digests before invoking `AgentPackageArtifactPublisher`. Only after verification does the existing reserve → store → read-back → catalog-commit protocol begin.

The service deliberately does not own HTTP transport, trust-store construction, storage selection, scheduler lifecycle, authentication or tenant authorization. Those are host responsibilities and remain separate from the portable agent-package contract. New upload adapters should call this service rather than call the artifact store or catalog directly.

Unit coverage proves a valid signed package reaches the publisher and an invalid signature is rejected before a catalog reservation is acquired. This is an application boundary, not yet production HTTP publication: no upload endpoint or operator trust-key configuration is added in this increment. The JDBC/filesystem integration test remains the real persistence contract. Automatic GC remains disabled.


## M1.13.18 — operator publisher trust file contract

The REST host now has a strict, bounded file parser for publisher trust entries. Each entry binds publisher ID, key ID, an Ed25519 X.509 public key, allowed package-ID namespace prefixes, an ISO-8601 validity interval and explicit revocation state. Duplicate coordinates, malformed entries, invalid keys, invalid UTF-8, non-regular/symlink paths and files larger than 1 MiB are rejected. The parser creates no implicit keys and refuses empty trust documents.

The format and rotation procedure are documented in [Agent Package Publisher Trust Configuration](AGENT-PACKAGE-PUBLISHER-TRUST.md). This increment intentionally stops before CDI registration/runtime property wiring: `ReleaseConfig` currently treats an injected trust store as an opt-in signal for dependency trust verification, so adding an unconditional empty trust bean would silently change existing release behavior. The next host-wiring step must preserve that opt-in contract while ensuring publication cannot run without an explicit trust file. No HTTP upload endpoint is added here. Automatic GC remains disabled.
