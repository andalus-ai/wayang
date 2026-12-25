# Agent Package Artifact Retention and Garbage Collection

> Status: M1.13 design contract. This document defines the safety protocol; it does not enable deletion. Until the claim protocol, storage deletion adapters and lifecycle integrations are implemented and tested, artifact objects and coordinate rows must remain immutable and must not be garbage-collected.

## Goals and boundaries

The JDBC catalog is authoritative for package-coordinate ownership and digest lifecycle. Filesystem/S3 stores own bytes, but do not decide whether an artifact is collectible. A digest may be shared by many package coordinates; one coordinate becoming unreferenced never proves the blob is collectible. Candidate queries are advisory, not deletion authorization. Deletion is opt-in, dry-run by default and disabled by default. Arbitrary blob deletion must not be exposed to package consumers.

The existing coordinate table and owner-reference ledger remain the source of truth. M1.13 implementation should add digest-level lifecycle and durable GC claim state rather than trying to coordinate destructive operations using `findUnreferencedBefore`.

## Required digest lifecycle record

A normalized implementation may use digest and GC-job tables. It must persist:

| Field | Meaning |
|---|---|
| `artifact_sha256` | Full lowercase SHA-256 digest; primary key |
| `state` | `AVAILABLE`, `GC_CLAIMED`, or `DELETING` |
| `created_ms` | First known registration time |
| `unreferenced_since_ms` | First time no retained coordinate/owner reaches this digest |
| `claim_token` | Random opaque fencing token |
| `lease_until_ms` | Claim expiry |
| `attempt_count` | Bounded retry accounting |
| `last_error` | Sanitized diagnostic |
| `updated_ms` | Last state transition |

## Concurrency protocol

All operations that can make an artifact reachable or unreachable must serialize on the same digest lifecycle row.

### Publication and registration

1. Store verified archive bytes using the immutable digest key.
2. In a catalog transaction, create or lock the digest lifecycle row.
3. If state is `GC_CLAIMED` or `DELETING`, abort with a retryable conflict.
4. Insert the immutable package coordinate and associate it with the digest.
5. Commit.

A failed registration may leave an unreferenced object. That is safe: it is an orphan candidate, not a reachable artifact. Grace period accommodates retries and delayed commits.

### Retain and release

- Retain locks the digest lifecycle row before inserting the owner reference and succeeds only in `AVAILABLE`.
- Release removes the exact owner reference in the same transaction as the owning installation/release/deployment state transition.
- Coordinate retention and digest reachability are distinct. Policy must explicitly retire an unreferenced coordinate, then recompute whether any coordinate or owner still reaches its digest.
- Existing JDBC installed-agent save/upgrade/uninstall transaction boundaries must remain atomic; do not introduce eventually consistent retention.

### Claim

The JDBC catalog exposes a single-digest `claimDigest` operation. A collector may claim a digest only after the grace period and one database transaction has:

1. Locked the digest lifecycle row.
2. Rechecked that no retained owner references any coordinate for this digest.
3. Rechecked that no non-retired coordinate maps to this digest.
4. Changed state from `AVAILABLE` to `GC_CLAIMED`.
5. Written a fresh server-generated UUID claim token, lease expiry and incremented attempt count.

An expired `GC_CLAIMED` or `DELETING` lease can be reclaimed under the same row lock. Reclaim rotates the token and increments the attempt count; a recovered `DELETING` item must repeat deletion idempotently. Lease durations are bounded to 1 second–1 hour. The JDBC methods `renewDigestClaim`, `beginDigestDeletion` and `releaseDigestClaim` all compare the digest and current token; expired or superseded tokens are rejected. The deletion transition rechecks reachability while holding the digest row lock.

Claim is compare-and-set/fenced. A stale worker cannot renew, enter deletion or release a claim after its token has been superseded. New retain/publication cannot pass the same digest row lock while a claim is active. These methods only manage catalog state; no storage deletion capability or collector is enabled.

### Delete and finalize

Database and object-store deletion are not one atomic transaction:

1. Validate claim token and lease; transition to `DELETING` in a short catalog transaction.
2. Delete using a GC-only storage capability. S3 should use version/ETag preconditions where supported; filesystem deletion must serialize by digest and verify expected content.
3. Missing objects count as idempotent success. Classify permission, network and precondition failures for retry or operator action.
4. Finalize in a new transaction only if the same fencing token owns `DELETING`. Remove retired coordinate rows/pointers and the digest lifecycle row, or retain a completed tombstone for audit.
5. A crash after object deletion but before finalization is recovered by retrying; missing object is success. A crash before deletion is recovered after lease expiry.

Never delete a blob first and then discover a retained coordinate still points to it.

### Lease recovery

- Claims have bounded leases and monotonically increasing attempt counts.
- Reclaiming an expired claim rotates the fencing token.
- Old tokens cannot renew, delete or finalize.
- Renewal is explicit and token-checked.
- Retry uses bounded exponential backoff with jitter and a maximum attempt policy.
- Terminal failures remain visible for operator intervention.

## Storage adapter boundary

Do not add public `delete(digest)` to ordinary `AgentPackageArtifactStore`. Introduce a separate administrative capability such as `CollectableAgentPackageArtifactStore`, available only to the GC service. Delete requires an opaque catalog-issued claim capability, accepts only a validated digest, is idempotent for absent objects and returns a structured outcome. It must not accept package IDs, versions, arbitrary keys or paths.

Filesystem:
- Derive object path only from validated digest.
- Acquire a process-safe per-digest lock.
- Verify bytes still match digest before unlinking.
- Never follow symlinks outside repository root.
- Coordinate pointers are removed only through catalog/store coordination, never by guessing paths.

S3:
- Derive key only from validated digest.
- Use version ID / ETag conditional deletion where provider supports it.
- Unsupported conditional delete is a capability limitation, not permission to use HEAD-then-unconditional-DELETE.
- Coordinate pointers are separate objects and cannot be removed before catalog coordinate retirement.
- New publication of the same digest is blocked during claim/deletion.

## Operational policy

Explicit configuration, disabled by default:
- `enabled=false`
- configurable grace period (recommended minimum: 7 days)
- bounded batch size and worker concurrency
- claim lease and renewal interval
- retry/backoff and maximum attempts
- dry-run default
- maximum deletions per run / rate limit

Dry-run must not create claims or mutate storage. It reports candidate digest, coordinates, age, reference counts and qualification reason.

Audit/metrics: candidate/claimed/deleted counts, bytes reclaimed, retries, stale-token rejection, lease expiry, failures and oldest unreferenced age. Avoid secrets and unauthorized tenant-sensitive metadata.

## Required tests before enabling deletion

1. Concurrent retain racing with GC claim: either retain commits and GC cannot claim, or claim commits and retain gets retryable conflict.
2. Two coordinates sharing a digest: retiring one never deletes shared bytes.
3. Concurrent publication of same digest during claim: registration is blocked until finalization, then retry succeeds.
4. Stale worker cannot renew, delete or finalize after lease reclamation.
5. Crash after claim, after `DELETING`, after object deletion and before finalization; recovery is idempotent.
6. Repeated deletion of absent object succeeds.
7. S3 conditional-delete and filesystem per-digest locking tested against actual adapters.
8. Dry-run is mutation-free and deletion disabled unless explicitly enabled.
9. Owner release is scoped and cannot release another tenant/project's references.
10. Foreign keys and transactional install/upgrade/uninstall behavior remain intact.

## Rollout

1. Add digest lifecycle/claim persistence and transactional catalog methods; do not delete bytes.
2. Add dry-run collector and reports; validate accounting against production-like data.
3. Add GC-only filesystem deletion and concurrency/crash tests.
4. Add S3 deletion only after provider conditional-delete capabilities are verified.
5. Enable deletion behind explicit administrative configuration, initially small batches and long grace period.
6. Add dashboards and restore/incident procedures.

## Current implementation status

M1.13.1 adds one durable lifecycle row per digest and serializes registration, retain and owner release on that row. M1.13.2 adds a nullable `retired_ms` marker to package coordinates and a transactional `retireUnreferenced` operation. Retired coordinates are no longer resolvable or retainable, and cannot be republished under the same coordinate. Retirement does not delete bytes or remove catalog rows.

A digest remains reachable while any non-retired coordinate maps to it, regardless of whether that coordinate currently has an owner reference. Published package coordinates remain available to package consumers until explicitly retired. Only retiring the final active coordinate starts the digest-level grace clock.

The schema migration reconciles existing lifecycle rows with active coordinates, clearing any previously inferred unreferenced timestamp. Candidate queries remain advisory. M1.13.3 adds atomic single-digest claim, bounded lease renewal, deletion-phase transition, failure release, expired-lease recovery and token fencing. Integration coverage exercises active-coordinate exclusion, shared lifecycle state, claim exclusivity, lease renewal, stale-token rejection and recovery from an expired `DELETING` claim. Catalog implementations that do not provide these administrative claim operations fail closed through default unsupported-operation methods; the JDBC catalog is the current implementation. The catalog still has no collector or deletion coordinator. M1.13.4 introduces the separate `CollectableAgentPackageArtifactStore` SPI and opaque `ArtifactDeletionPermit` contract. The ordinary `AgentPackageArtifactStore` remains read/write-only. The permit can only be constructed within the artifact administration package from a catalog `DigestClaim`; the coordinator must still perform the token-fenced `DELETING` transition immediately before invoking the privileged capability. The filesystem adapter implements the capability with a shared per-digest lock for publication/deletion (striped JVM locks plus OS file locks), bounded-size and SHA-256 verification before unlink, no-follow checks for object paths, and idempotent handling of absent objects. It never removes coordinate metadata. S3 does not implement the capability. Automatic collection remains disabled; production wiring must expose the privileged interface only to the administrative GC coordinator.
