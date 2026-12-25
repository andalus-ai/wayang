# Agent Package Artifact GC coordinator

The M1.13.6 coordinator is an explicitly invoked administrative service. It is
not registered as a scheduler, startup observer, or default runtime service.

## Pass behavior

1. Read at most the configured batch size of digest lifecycle candidates.
2. In dry-run mode, return the candidate count without claiming or mutating anything.
3. For each candidate, ask the catalog for a fresh claim. The catalog's transactional
   reachability and grace-period checks remain authoritative.
4. Transition the live claim to `DELETING`, renew its lease, and create the opaque
   deletion permit.
5. Invoke only the privileged `CollectableAgentPackageArtifactStore` capability.
6. Finalize catalog metadata with the same fencing token.

The filesystem store serializes publication and deletion with its per-digest lock,
verifies content integrity, refuses symlinks/non-regular files, and treats an absent
object as an idempotent success.

## Failure and recovery

Failures are isolated per digest and returned as bounded diagnostics. A live claim
is released back to `AVAILABLE` after a recoverable failure. If a lease expires or
the token is superseded, release/finalization fails closed; a later pass may reclaim
the expired lease and repeat idempotent deletion.

The candidate scan is advisory only. It excludes currently reachable data for
efficiency, but `claimDigest` and `beginDigestDeletion` recheck reachability under
the catalog lifecycle lock.

## Operational guardrails

- No automatic scheduling or startup activation.
- Dry-run is read-only.
- Grace period must be positive.
- Batch size is bounded to 1–1000.
- Lease duration is bounded to 1 second–1 hour.
- S3 is not wired to the privileged deletion capability.
- Operators must explicitly construct and invoke the coordinator.
