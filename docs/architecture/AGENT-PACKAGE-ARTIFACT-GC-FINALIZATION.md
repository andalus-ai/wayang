# Agent Package Artifact GC: catalog finalization increment

This note records the M1.13.5 finalization boundary. It complements
[Agent Package Artifact Retention and Garbage Collection](AGENT-PACKAGE-ARTIFACT-GC.md).

## Ordering

The storage object must be deleted (or confirmed absent) before catalog finalization.
The finalizer is a separate administrative capability and is not exposed through
`AgentPackageArtifactStore`.

The JDBC finalizer performs one transaction:

1. Lock the digest lifecycle row.
2. Require state `DELETING`, the exact current fencing token, and a lease that is
   still live according to database time.
3. Recheck that no active package coordinate or owner reference reaches the digest.
4. Delete only retired coordinate rows with no owner references.
5. Delete the lifecycle row using the same digest, state, token, and live-lease
   predicate.
6. Commit both metadata removals together.

A missing, expired, stale, or reachable claim returns `false` without removing
catalog metadata. Malformed digest/token inputs are rejected. The operation is
idempotent: a second call after successful finalization returns `false`.

## Recovery semantics

If storage deletion succeeds but the process crashes before finalization, a
subsequent worker may reclaim the expired `DELETING` lease, repeat the idempotent
storage deletion, and finalize with its newly rotated token. A stale worker cannot
finalize after token rotation.

This increment does not introduce a collector, background worker, automatic
deletion, dry-run reporting, or S3 deletion. Those remain separate follow-up work.
