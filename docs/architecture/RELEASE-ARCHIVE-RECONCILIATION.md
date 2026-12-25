# Release Archive Reconciliation

> Status: M1.10.8 design. This document specifies a read-only reconciliation increment. It does not claim that a scanner, API, repair operation or garbage collector is implemented.

## Purpose

Wayang stores generated release ZIPs as immutable SHA-256-addressed files and records their ownership in PostgreSQL. The filesystem and database cannot commit atomically. A process can publish a file and then fail before the release transaction commits, leaving an untracked file. Conversely, operator action, storage loss or corruption can leave a database object row whose file is absent or invalid.

M1.10.8 introduces a bounded, read-only report that compares these two inventories. It is an operational diagnostic and a prerequisite for any future retention or deletion work.

## Reconciliation inputs

The report compares two independent inventories:

1. **Database ledger** — wayang_release_archive_object and wayang_release_archive_reference, joined to wayang_release_record where release ownership needs to be explained. The object row is the content-addressed metadata record; reference rows identify owners. A release record is not a substitute for its archive reference.
2. **Filesystem inventory** — digest-addressed objects under the configured wayang.release.archive-directory, using the existing two-level layout <root>/<first-two>/<next-two>/<sha256>.zip.

The scan must not infer a file's digest from its filename alone. It reads each candidate through a no-follow regular-file check, enforces the configured archive byte limit, and recomputes SHA-256. Symbolic links, directories at object paths, malformed digest paths and unexpected files are reported separately; they are never followed or treated as valid objects.

Temporary upload files (for example, .release-*.tmp) are not release objects. They may be counted as operational residue, but the reconciler must not remove them.

## Report classifications

Each database object and filesystem candidate receives one classification:

| Classification | Meaning |
| --- | --- |
| REFERENCED_PRESENT_VALID | Ledger object has one or more owners and a matching regular file whose bytes hash to its path digest |
| REFERENCED_MISSING | Ledger object has one or more owners, but no corresponding file exists |
| REFERENCED_CORRUPT | A file exists at the expected path but is not a valid bounded object matching the digest |
| UNREFERENCED_LEDGER_OBJECT_PRESENT_VALID | Ledger object has no owners and a matching valid file; this is only a purge candidate for a later policy |
| UNREFERENCED_LEDGER_OBJECT_MISSING | Ledger object has no owners and no corresponding file |
| UNTRACKED_FILESYSTEM_OBJECT_VALID | Valid digest-addressed file has no matching ledger object row; likely an upload whose database transaction did not commit |
| UNTRACKED_FILESYSTEM_OBJECT_CORRUPT | Digest-addressed file has no ledger row and fails path/content/size validation |
| UNEXPECTED_FILESYSTEM_ENTRY | Entry under the root does not match the supported object layout or is not a regular object file |

A database object with a reference whose owner cannot be resolved to its owning record is an additional **orphaned-owner-reference** finding. It is not equivalent to an unreferenced object: the reference must remain protective until its owner is investigated.

The report includes totals by classification, scan start/end time, configured root identifier (not sensitive absolute paths by default), byte limits, and bounded per-object findings. It must not expose tenant secrets, archive contents, signatures or private filesystem paths to ordinary project users.

## Safety and consistency requirements

- **Read-only:** no file writes, deletes, moves, repairs, ledger inserts/deletes or owner changes.
- **Bounded:** cap object count, per-file bytes, total bytes scanned, traversal depth, report size and execution time. Reaching a cap produces an explicit incomplete report, never a clean result.
- **No-follow:** never traverse symbolic links; reject path escapes and non-regular object entries.
- **Digest verification:** hash actual bytes. Do not trust file names, database digests or filesystem metadata as proof of content integrity.
- **No false-clean result:** distinguish missing storage, corrupt bytes, untracked files, orphan references and scan-limit exhaustion.
- **Observational snapshot:** database and filesystem scans are not one atomic snapshot. Record the interval and report that concurrent release publication can change the inventory during a scan. Findings are observations, not deletion authorization.
- **Operator-only:** expose through an administrative capability with audit logging. Do not make the inventory globally available through project-scoped release history or download APIs.
- **No automatic repair:** even a seemingly obvious missing ledger row must not be inserted automatically; the original release transaction and ownership context may need investigation.


## Initial filesystem inventory implementation

The first code increment adds `FileSystemReleaseArchiveInventory` in `wayang-api-rest`. It is deliberately a storage-specific inventory primitive, not yet the complete M1.10.8 reconciliation service.

Implemented behavior:

- Walks the configured archive root without enabling symbolic-link traversal.
- Recognizes only the existing two-level lowercase SHA-256 object layout.
- Hashes actual file bytes and distinguishes valid objects from digest/path mismatches.
- Reports unexpected paths and non-regular entries without opening them as archives.
- Enforces maximum visited entries, per-object size and total bytes read; limit exhaustion sets `complete=false`.
- Returns relative paths and immutable findings; it does not return archive bytes or mutate files.

The scanner does not yet compare PostgreSQL ledger rows, detect missing referenced objects or orphan owner references, expose an operator endpoint, or enforce a wall-clock deadline. Those remain outstanding M1.10.8 work. Its report is not an atomic snapshot and must never be used as deletion authorization.


## Initial PostgreSQL ledger inventory implementation

The JDBC adapter `JdbcReleaseArchiveLedgerInventory` provides a bounded, read-only snapshot of archive object rows and owner references.

- Reads object digests, creation times and reference counts from `wayang_release_archive_object` and `wayang_release_archive_reference`.
- Resolves the currently supported `release` owner type against `wayang_release_record` using the same canonical tenant/project/release tuple used by the ownership ledger.
- Distinguishes an owner type that can be checked from an owner that was checked but is missing. Other owner types are explicitly marked as not yet checkable rather than being falsely declared valid or orphaned.
- Applies independent object and reference result limits. If an additional row exists beyond either limit, the scan fails explicitly instead of returning a truncated snapshot as complete.
- Uses a read-only JDBC connection and rolls back the read transaction; it performs no ledger writes.

This is a JDBC inventory primitive, not yet the combined filesystem/database reconciliation coordinator. It does not identify missing filesystem objects, validate file bytes, infer ownership for unsupported owner types, or expose an operator API. The snapshot is bounded but not a globally atomic snapshot with the filesystem.


## Combined reconciliation coordinator

`ReleaseArchiveReconciliationCoordinator` combines a JDBC ledger snapshot with a filesystem inventory and emits immutable classifications. It is a pure coordinator over the two read-only adapter results; it does not open connections or access files itself.

The coordinator:

- Classifies referenced and unreferenced ledger objects against the observed filesystem digest inventory.
- Identifies valid/corrupt filesystem objects that have no ledger object row.
- Preserves unexpected filesystem-entry findings.
- Emits orphaned-owner-reference findings only for owner types whose lookup is explicitly supported and whose owner record is absent.
- Emits `INDETERMINATE_LEDGER_OBJECT` instead of claiming an object is missing when the filesystem scan is incomplete.

The coordinator is not yet an operator API or a scheduled job. The database snapshot and filesystem scan are separate observations and may describe different instants. Unsupported owner types are not declared healthy; they remain outside the current orphan-detection coverage. No repair, mutation or deletion operation exists in this increment.

## Future deletion gate

M1.10.8 does not authorize garbage collection. A later GC increment must not delete an object merely because one report labels it unreferenced.

Before deletion is enabled, the implementation must provide all of the following:

1. An explicit retention policy for every owner class, including release history, installed agents and any future deployment, publication, backup or external consumers.
2. A minimum grace period and repeated observations for filesystem-only objects. A single scan cannot distinguish a crashed writer from an object still being published.
3. An atomic database claim protocol. Retain operations and GC must serialize on the same archive-object row; a claim must be rechecked against all owner references immediately before deletion.
4. A durable deletion state or quarantine protocol so a process crash between claim and filesystem deletion is recoverable.
5. A storage-backend contract for conditional delete and integrity-aware listing; filesystem semantics must not be assumed for S3-compatible or replicated stores.
6. Audit records for candidate selection, claim, deletion, failure and recovery.

The existing release write path registers the archive object and owner reference in the release transaction. A future claim protocol must explicitly coordinate with that write path; a report or grace-period query alone cannot prevent a concurrent retain/delete race.

## Implementation sequence

- **M1.10.8 — Read-only reconciliation:** inventory both stores, verify file bytes, classify findings, expose bounded operator report and tests. No mutation.
- **M1.10.9 — Retention and GC protocol:** define owner lifecycle, retention policy, atomic claim/final-check, quarantine/recovery and conditional deletion. Keep disabled until concurrency and crash-recovery tests pass.
- **Later — Additional storage backends:** add object-store inventory and conditional deletion behind the same storage contract; do not couple the core report to filesystem paths.

## Acceptance criteria for M1.10.8

- Detects referenced files that are missing or corrupt.
- Detects valid filesystem objects without a ledger object row.
- Detects ledger objects with no owner references without deleting them.
- Detects malformed paths, symlinks and non-regular entries without following them.
- Enforces per-object and total scan bounds and marks partial reports incomplete.
- Reports orphan owner references distinctly.
- Has tests for concurrent publication observation, corrupt bytes, missing files, untracked valid files, bounds and symlink safety.
- Demonstrates that the operation makes no filesystem or database mutations.


## Platform operator authorization boundary

The existing Wayang `Permission.ADMIN` and `Role.ADMIN` are tenant-scoped. They are not suitable for archive reconciliation: the database ledger and configured archive directory are shared infrastructure and can contain objects belonging to multiple tenants.

The REST module now provides `PlatformOperatorAuthorizer` as a separate authorization boundary:

- The authenticated `Principal` is still established by the existing JWT, Numu or local authentication mode.
- Platform access is granted only when the authenticated `Principal.userId()` exactly matches an operator subject in `wayang.platform.operator-subjects`.
- An empty or unset allowlist denies everyone, including tenant administrators.
- Tenant ADMIN is not promoted to platform operator, and no tenant permission or JWT role is implicitly treated as platform authority.
- The allowlist is configuration owned by the platform deployment; it is not writable through tenant APIs.

This increment adds the authorization primitive and unit tests only. It does not yet expose a reconciliation endpoint.

### Audit boundary

The existing `AuditService` is tenant-scoped and intentionally skips successful GET requests. It cannot safely represent a cross-tenant platform maintenance operation. The operator endpoint must not be exposed until a dedicated platform-scope audit event path is available. Reusing the tenant audit log or recording a global operation under an arbitrary tenant would be misleading and could leak cross-tenant metadata.

The next increment must add durable platform audit records (actor subject, operation, request bounds, outcome, timestamps and aggregate result counts; never archive contents or credentials) and then expose the bounded read-only report. The endpoint must call the platform authorizer before opening either inventory.


## Platform audit event persistence (M1.10.8c.2)

The platform audit foundation now has a transport-neutral `PlatformAuditEvent` / `PlatformAuditStore` contract and a PostgreSQL adapter.

- Platform audit is stored separately from tenant-scoped `wayang_audit`; no tenant ID is fabricated for a cross-tenant operation.
- A long-running operation is represented by two immutable rows sharing an operation ID: a `STARTED` event written before inventory access and a `COMPLETED` event written after success or failure. Rows are never updated.
- Each event captures the authenticated actor subject, operation, bounded request limits, operation start time, completion time where applicable, scan completeness, aggregate classification counts and a bounded failure code.
- Classification counts are stored in a child table in the same transaction as the completion event.
- The event model rejects unbounded subjects, invalid limits, negative counts, malformed classification names and inconsistent start/completion state.
- The JDBC schema is idempotently installed by `JdbcSchema.apply`. The database role should be granted SELECT and INSERT only on the platform audit tables; application code exposes no update/delete operation.

This increment does not yet wire the store into an endpoint or provide audit querying/retention administration. The next increment must ensure the STARTED event is durably appended before opening either inventory, and append a COMPLETED event for both success and failure. If audit persistence fails, the cross-tenant inventory operation must fail closed and must not proceed.


The first CI attempt caught a Java type-inference issue in the JDBC adapter's multi-catch rollback path (`Exception` inferred for the union type). The adapter now distinguishes `SQLException` from runtime failures before wrapping/rethrowing; a fresh CI run is required to verify the correction. The initial attempt did not complete a Wayang JDBC module build successfully.


## Audited platform reconciliation endpoint (M1.10.8c.3)

The REST API exposes `POST /api/v1/platform/release-archives/reconcile` for platform operators only. The authenticated principal is resolved first and must match the deployment-owned `wayang.platform.operator-subjects` allowlist; tenant ADMIN is not sufficient. Authorization happens before JDBC or filesystem inventory construction.

The request accepts optional bounds: `maxObjects` (default 10,000; maximum 100,000), `maxReferences` (default 50,000; maximum 500,000), `maxEntries` (default 100,000; maximum 1,000,000), and `maxBytes` (default is capped by the configured release archive maximum; maximum 1 GiB). The per-object and total filesystem byte bounds both use `maxBytes`.

The response contains only aggregate totals and non-zero classification counts. It does not return tenant IDs, owner IDs, archive digests, relative paths, absolute paths or archive bytes. An incomplete scan is explicitly returned as `complete=false`; it is never represented as a clean inventory.

The orchestration appends a durable platform-scope `STARTED` event before invoking the inventory supplier. If that append fails, neither inventory is opened. A `COMPLETED` event is appended for both successful (including bounded/incomplete) scans and failed scans. Failure codes are fixed bounded identifiers; exception messages and paths are not written to the audit record. If completion auditing fails, the endpoint fails closed and does not return the report. The endpoint is read-only: it does not repair, move or delete files or modify ledger ownership.

Production use requires `wayang.store=jdbc`, a configured PostgreSQL datasource, the platform audit schema installed by `JdbcSchema.apply`, a persistent archive directory, and an explicit operator subject allowlist. This endpoint is an observational report, not deletion authorization.


## M1.10.9a — Durable atomic GC claims (non-destructive foundation)

The PostgreSQL adapter now provides a durable claim protocol for one content-addressed archive digest.

- A claim is eligible only when the ledger object exists, its creation time is at or before the caller-supplied grace cutoff, and **no owner reference of any owner type** exists.
- Claim creation locks the archive-object row with `SELECT ... FOR UPDATE`, checks all references, and inserts a unique durable claim in the same transaction.
- The release-retain path now takes the same object-row lock before inserting an owner reference and refuses any digest with an outstanding claim. Therefore a concurrent retain and claim serialize: either the reference commits first and GC cannot claim, or the claim commits first and retain fails closed.
- Claims have opaque UUID fencing tokens, actor, timestamp and a constrained state (`CLAIMED` or `QUARANTINED`). The token is required for state transitions.
- Claims do not expire automatically. A crashed worker leaves a durable recovery record; a new worker must inspect it instead of stealing a potentially live claim based on a lease timeout.
- A claim can be released only while still `CLAIMED`. Once marked `QUARANTINED`, it cannot be silently released back to normal availability.
- The claim store can list bounded recovery work.

**Safety boundary:** this increment does not move or delete archive bytes, does not expose an operator endpoint, and does not schedule GC. `markQuarantined` is a ledger transition that must only be called after a storage adapter has confirmed a no-replace quarantine move. Final reference checks immediately before quarantine, storage conditional-move semantics, crash recovery, audit events and eventual deletion remain separate required steps. No reconciliation report is deletion authorization.


## M1.10.9c — Audited operator controls

The bounded platform-operator preview, claim and recovery-listing routes are specified in [RELEASE-ARCHIVE-GC-OPERATIONS.md](RELEASE-ARCHIVE-GC-OPERATIONS.md). They reuse the explicit platform subject allowlist and append-only platform audit stream. Preview is read-only; claim creation does not move archive bytes; recovery listing does not mutate claims.

Quarantine execution is not exposed as an HTTP action. The quarantine coordinator still needs to be integrated into a worker with corresponding audit events before automation is enabled. No delete action is introduced.
## M1.10.9b — Quarantine protocol (implementation proposed)

The implementation proposal is documented in [RELEASE-ARCHIVE-QUARANTINE.md](RELEASE-ARCHIVE-QUARANTINE.md). It adds a JDBC coordinator that holds the archive-object row lock while checking the active claim token, rechecking all archive owner references, invoking the storage operation and transitioning the claim to QUARANTINED in the same database transaction.

The filesystem primitive uses atomic hard-link creation as a no-replace operation, verifies SHA-256 at both names and removes the active name only after the quarantine name is verified. This deliberately permits a recoverable two-name crash window. Recovery must reuse the same durable claim token and inspect both names. Hard links require a same-filesystem quarantine directory; this is not a portable object-store contract.

The proposal has no scheduler, HTTP endpoint, audit workflow or deletion path. It has not yet been verified by CI or a PostgreSQL-backed concurrency test. A filesystem adapter must be invoked only with a trusted source-relative path and a storage root protected from untrusted concurrent mutation.
