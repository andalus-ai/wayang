# Release archive owner lifecycle and quarantine inventory (M1.10.9d.3)

This increment makes the supported release-owner lifecycle explicit and adds a separate, read-only inventory of quarantined bytes. It does not delete archive bytes or expose a permanent-delete operation.

## Release owner lifecycle

The archive ledger currently has one owner type with an authoritative lifecycle resolver: `release`.

- Creating immutable release metadata creates a `release` archive reference in the same transaction.
- Retiring a release releases its Agent Package references but intentionally keeps the generated ZIP archive reference. A retired release remains an archive owner.
- A separate, explicit owner-reference release is permitted only after the immutable minimum-retention policy supplied when the JDBC store is constructed, measured from the durable retirement timestamp. The operation itself accepts no retention override.
- The release-reference release locks the immutable release record and archive-object row. It refuses an active archive-wide hold, an active owner-scoped hold, an existing GC claim, a missing reference, or an unretired release.
- The reference deletion and an append-only owner-release evidence row commit in one PostgreSQL transaction. The evidence retains owner type/identity, digest, retirement time, actor, reason and release time.
- Repeated requests return `ALREADY_RELEASED` only when the append-only evidence row proves the earlier transition. Missing reference without evidence is an integrity finding, not success.

The owner-scoped hold key for a release is the SHA-256 of the canonical UTF-8 tuple `tenantId + newline + projectId + newline + releaseId`. This keeps the hold identifier bounded while binding it to the exact immutable release identity. Actor subjects must come from a trusted authenticated principal. The JDBC store is not an authorization service. The platform operator surface exposes `POST /api/v1/platform/release-archives/gc/owner-references/release`, protected by the explicit platform-operator subject allowlist. The request carries the tenant, project, release and an operator reason; the authenticated subject is always taken from the resolved principal. The minimum retention is constructor-bound from `wayang.release.archive-owner-minimum-retention-days` (default 30 days), never supplied by the caller. Paired append-only STARTED/COMPLETED audit events record only the aggregate outcome classification; request identifiers, reason, digest and exception details are excluded from the audit payload. The response omits the archive digest.

## Unknown owner types

Unknown owner types are never assumed orphaned or retired. They remain in the complete archive-reference table and therefore block claim/quarantine. The read-only ledger inventory now labels them `UNKNOWN_OWNER_REFERENCE` and marks the reconciliation snapshot incomplete because no authoritative owner resolver is registered. Adding a future owner type requires a lifecycle resolver and tests for active, retired, orphaned and released states before it can participate in GC.

For the currently supported `release` type, inventory distinguishes:
- active reference to an existing release;
- retired reference still intentionally retained;
- orphaned reference whose immutable release record is absent;
- owner reference whose archive digest has no corresponding ledger-object row (an integrity finding, distinct from an orphaned owner);
- archive-object row whose stored reference count differs from the independently observed owner-reference rows.

Retirement is an observation, not an automatic reference-release command.

## Independent quarantine inventory

The quarantine scanner verifies the actual quarantine layout `<root>/<first-two-digest-characters>/<64-character-digest>`. It:
- uses a bounded, read-only tree walk;
- rejects symlink roots, directories and non-regular files;
- hashes each object and checks its content address;
- enforces entry, per-object byte and total-byte limits;
- treats a missing root or truncated/unreadable scan as incomplete.

The reconciliation coordinator joins this filesystem report with durable GC claims:
- `QUARANTINED` plus matching verified bytes is `QUARANTINED_PRESENT_VALID`;
- a completed scan with no matching bytes is `QUARANTINED_MISSING`;
- mismatched bytes are `QUARANTINED_CORRUPT`;
- bytes found for a still-`CLAIMED` row are classified as an interrupted quarantine transition requiring recovery, not as unclaimed garbage;
- quarantine files without a durable claim are surfaced as unclaimed findings and are never adopted automatically.

References without a ledger-object row and archive-object reference-count drift are reported independently of owner lifecycle classification; a valid owner record must not conceal a broken archive-ledger relationship. A complete scan means the inventory was fully observed; it does not mean every finding is healthy. Any corrupt, missing, unknown, orphaned or interrupted state remains a blocker for future deletion policy.

## Concurrency and safety

Owner-reference release and legal-hold placement serialize on the same archive-object row used by GC claim creation. Thus:
- a hold placed first prevents owner-reference release;
- owner-reference release committed first is visible to a subsequent claim;
- a claim already present prevents a late owner-reference release;
- release retirement and owner-reference release serialize on the immutable release record.

No storage bytes are removed by this lifecycle transition. No scheduler, worker, CLI command, HTTP owner-release endpoint or permanent-delete method is introduced. Unknown owner types remain retained. Quarantined bytes remain retained pending later governance and backend-conformance phases.

## Inventory snapshot consistency

The JDBC ledger inventory runs its object-count and owner-reference queries in one read-only PostgreSQL `REPEATABLE READ` transaction. This prevents concurrent owner-reference changes from appearing in only one half of the inventory report. The scan remains bounded and read-only; it does not repair ledger rows or infer ownership for unknown owner types.
