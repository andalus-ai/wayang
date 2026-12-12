# Agent Package Artifact Publication and GC Coordination

## Status

Proposed design; implementation is not enabled by this document. Artifact garbage collection must remain explicitly invoked and must not be scheduled or started automatically until this protocol is implemented and validated.

## Problem

Artifact publication spans two independently durable systems: the artifact catalog (coordinates, owner references, and digest lifecycle) and the artifact store (immutable bytes in filesystem or S3).

A filesystem digest lock protects operations inside that store. It does not serialize a publisher with a JDBC catalog GC claim, and it cannot coordinate an S3 store with the catalog. Holding a database transaction open while uploading to object storage is not acceptable: uploads can be slow, fail, or be retried.

An unsafe interleaving is: a publisher starts writing digest D; GC claims D while the catalog still considers it unreferenced; the publisher finishes writing; GC deletes D and finalizes its lifecycle; the publisher then attempts to register the coordinate. Depending on timing, publication fails after writing bytes or leaves stale store-side metadata. A prior catalog check followed by an unprotected upload has the same check/use race.

## Required invariant

For a digest D, publication and GC claim must have a single catalog-serialized winner:

- If a publication reservation for D commits first, GC must not claim D while that reservation is live.
- If a GC claim for D commits first, publication reservation must fail before any object bytes are written.
- A coordinate becomes visible to readers only after immutable bytes are stored and verified.
- Expired reservations are judged using database time.
- A stale publisher token must never complete, renew, or cancel a newer reservation.

This applies equally to filesystem and S3 adapters. Store-local locks remain useful for byte-level safety, but are not the publication/GC coordination mechanism.

## Proposed catalog protocol

Add a durable publication-reservation ledger keyed by an opaque reservation token and indexed by digest. A reservation records the validated SHA-256 digest, unguessable token, lease expiry, creation/update timestamps, and bounded diagnostic state when aborted.

Expose a narrow catalog API with operations equivalent to:

- `reservePublication(digest, leaseDuration)`: transactionally lock/create the digest lifecycle row, reject GC_CLAIMED or DELETING, and create a live reservation.
- `renewPublication(digest, token, leaseDuration)`: extend only the matching live reservation using database time.
- `completePublication(digest, token, coordinate, metadata)`: require the live token, verify the digest lifecycle is publishable, insert coordinate and lifecycle/reference metadata, then remove the reservation in one transaction.
- `abortPublication(digest, token, diagnostic)`: remove only the matching reservation; idempotent for an already completed/aborted token.
- Expired-reservation cleanup: remove only expired reservations using database time. Cleanup must be safe to retry.

Exact method names and schema can change during implementation; the serialization and fencing semantics are mandatory.

## Publication sequence

1. Validate package metadata, archive size, and digest before reservation.
2. Reserve the digest in the catalog. If denied, do not write bytes.
3. Upload immutable bytes to the selected artifact store.
4. Verify the stored object using the store's normal integrity contract.
5. Complete the reservation and publish the coordinate in one catalog transaction.
6. If upload or completion fails, abort when possible. If the process crashes, the reservation lease eventually expires and can be cleaned up.
7. A retry may safely upload the same content-addressed object; object creation must remain idempotent and coordinate binding immutable.

For uploads that may exceed the lease, renew before expiry. If renewal fails, the publisher must stop and must not complete the coordinate. A late upload may leave unreferenced bytes; it must never create a catalog-visible coordinate without a valid reservation.

## GC integration

The existing digest claim remains the authoritative GC gate. In the same catalog transaction that locks the digest lifecycle row and rechecks coordinate reachability, claim must also reject any live publication reservation for that digest.

Expired reservations do not block GC after their database-time lease expiry. Claim must perform the live-reservation check itself; it must not depend on a separate cleanup job running first.

- Reservation commits first: claim sees the live reservation and declines.
- Claim commits first: reservation sees GC_CLAIMED/DELETING and declines.
- Lease expires: publisher cannot renew or complete with the expired token; GC may claim after rechecking all other reachability constraints.

Publication tokens and GC claim tokens are separate capabilities and must never be interchangeable.

## Recovery and failure handling

| Failure point | Required recovery |
| --- | --- |
| Before reservation | No catalog or object-store state created. |
| After reservation, before upload | Lease expires or publisher aborts; no coordinate is visible. |
| During upload | Retry/abort; partial bytes must not be accepted as verified content. |
| After upload, before completion | Retry completion with the live token, or let it expire; unreferenced bytes remain subject to the normal grace period. |
| After completion response is lost | Retry is idempotent and returns the already-published coordinate only when digest and immutable metadata match. |
| Reservation lease expires during upload | Renewal/completion fail; publisher must not publish. A late object is unreferenced and eligible only through normal GC grace and fencing. |
| GC claim wins before reservation | Reservation fails before store write. |

## Compatibility and rollout

- Keep existing catalog implementations source-compatible with default fail-closed methods, following the established pattern for optional catalog capabilities.
- Do not silently fall back to store-only publication when reservation is unsupported.
- Existing coordinates and owner references remain authoritative; package identity and coordinate immutability do not change.
- Filesystem and S3 stores remain content-addressed byte stores. They do not decide catalog reachability.
- Keep GC manual, opt-in, bounded, and disabled by default throughout rollout.
- Do not add a scheduler, startup hook, or automatic deletion as part of reservation implementation.

## Required tests before enabling the protocol

1. Reservation commits before claim: claim is denied while the reservation lease is live.
2. Claim commits before reservation: reservation is denied and the store is not called.
3. Expired reservation: stale token cannot renew or complete; GC can claim after expiry.
4. Concurrent reserve/claim: a repeated race test proves exactly one operation wins.
5. Two reservations for the same digest: both can complete safely without allowing GC between them.
6. Upload failure: reservation is released or expires; no coordinate is visible.
7. Crash after upload before completion: retry with a live token is idempotent; an expired token cannot publish.
8. Completion response lost: retry returns the same immutable coordinate.
9. GC recovery: publication cannot revive a digest after deletion begins or after finalization.
10. Run the catalog contract tests against JDBC; storage-specific tests remain separate.

## Non-goals

This protocol does not implement artifact download, marketplace distribution, package activation, automatic GC scheduling, cross-region replication, or a distributed lock inside each storage adapter.
