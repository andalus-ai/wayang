# Audited release archive GC operations (M1.10.9c)

This increment provides platform-operator controls for previewing candidates, creating durable claims, and inspecting claims that need recovery. Every operation appends a STARTED event before work and a COMPLETED event after it. Audit events contain aggregate counts and fixed failure codes, not archive digests, tenant IDs, owner IDs, paths or exception messages.

## Authorization

All routes are protected by the existing `PlatformOperatorAuthorizer` subject allowlist. Authorization runs before JDBC store construction or access. Tenant ADMIN is not sufficient.

## Routes

| Route | Behavior |
|---|---|
| `POST /api/v1/platform/release-archives/gc/preview?graceBeforeMs=...&limit=...` | Dry-run candidate preview; default limit 100, maximum 1,000. Does not create claims or mutate storage. |
| `POST /api/v1/platform/release-archives/gc/claims/{digest}?graceBeforeMs=...` | Attempts one durable UUID-fenced claim. No bytes are moved. |
| `GET /api/v1/platform/release-archives/gc/claims?limit=...` | Bounded recovery inventory of CLAIMED and QUARANTINED claims. |
| `POST /api/v1/platform/release-archives/gc/claims/{digest}/quarantine` (JSON body: `{"claimToken":"..."}`) | Explicit platform-operator quarantine action, fenced by the durable claim UUID. The filesystem path is derived server-side from the digest. |
| `GET /api/v1/platform/release-archives/gc/quarantine-inventory?limit=...&maxEntries=...&maxBytes=...` | Bounded, read-only reconciliation of durable claims against independently hashed quarantine bytes. Returns aggregate classifications only; incomplete snapshots are not clean inventories. |
| `POST /api/v1/platform/release-archives/gc/owner-references/release` | Explicitly releases one retired release-owner reference after the server-configured minimum retention, with no active matching hold or GC claim. Requires tenant/project/release identifiers and a reason in the JSON body. Never deletes archive bytes. |

The caller supplies an explicit epoch-millisecond grace cutoff. The preview query selects only archive objects older than or equal to that cutoff, with no row in the complete archive-reference table and no existing GC claim. It is an observation, not a reservation: the subsequent claim operation repeats the eligibility check under the archive-object row lock.

The preview response includes content digests so a platform operator can select a candidate for a claim. It does not expose tenant or owner identifiers. The claim response returns the fencing token to the authorized operator.

## Audit events

The append-only platform audit stream distinguishes:
- `RELEASE_ARCHIVE_GC_PREVIEW`
- `RELEASE_ARCHIVE_GC_CLAIM`
- `RELEASE_ARCHIVE_GC_RECOVERY`
- `RELEASE_ARCHIVE_GC_QUARANTINE`
- `RELEASE_ARCHIVE_GC_QUARANTINE_INVENTORY`
- `RELEASE_ARCHIVE_OWNER_REFERENCE_RELEASE`

Each operation emits paired STARTED/COMPLETED facts sharing an operation ID. Completion records contain aggregate classifications only. Failure events use the fixed code `RELEASE_ARCHIVE_GC_FAILED`; exception text and request digests are not copied into the audit stream.

## Safety boundary and remaining work

- Preview is dry-run by default and has no side effects.
- Claim creation is durable but does not move bytes.
- Recovery listing is read-only; it does not steal claims or release quarantined claims.
- Quarantine is an explicit operator action, not an unattended worker. It validates the UUID claim token and repeats the complete owner-reference check while holding the archive-object row lock through the no-replace filesystem move and durable state transition.
- The endpoint accepts no path. It derives the active object path from the normalized digest and the existing two-level content-addressed layout. The configured quarantine root (`wayang.release.archive-quarantine-directory`) must be disjoint from, and on the same filesystem as, `wayang.release.archive-directory`.
- The quarantine operation is audited with STARTED/COMPLETED events and aggregate outcomes only. Audit records do not contain the digest, claim token, paths or exception text.
- Owner-reference release is explicit and operator-only. Its minimum retention is configured by `wayang.release.archive-owner-minimum-retention-days` (default 30 days), not supplied by the request. Audit events record only outcome classifications; the response omits the digest.
- There is no scheduler and no irreversible deletion. Quarantined bytes remain retained pending a separately approved deletion policy.
- PostgreSQL-backed coordinator/concurrency/recovery tests and a green full CI baseline remain required.
