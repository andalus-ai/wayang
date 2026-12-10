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

The caller supplies an explicit epoch-millisecond grace cutoff. The preview query selects only archive objects older than or equal to that cutoff, with no row in the complete archive-reference table and no existing GC claim. It is an observation, not a reservation: the subsequent claim operation repeats the eligibility check under the archive-object row lock.

The preview response includes content digests so a platform operator can select a candidate for a claim. It does not expose tenant or owner identifiers. The claim response returns the fencing token to the authorized operator.

## Audit events

The append-only platform audit stream distinguishes:
- `RELEASE_ARCHIVE_GC_PREVIEW`
- `RELEASE_ARCHIVE_GC_CLAIM`
- `RELEASE_ARCHIVE_GC_RECOVERY`

Each operation emits paired STARTED/COMPLETED facts sharing an operation ID. Completion records contain aggregate classifications only. Failure events use the fixed code `RELEASE_ARCHIVE_GC_FAILED`; exception text and request digests are not copied into the audit stream.

## Safety boundary and remaining work

- Preview is dry-run by default and has no side effects.
- Claim creation is durable but does not move bytes.
- Recovery listing is read-only; it does not steal claims or release quarantined claims.
- This increment does not expose a quarantine or delete endpoint.
- Quarantine execution must use the M1.10.9b coordinator and trusted storage adapter. Its audit integration remains to be wired into the worker orchestration before enabling an automated worker.
- There is no scheduler and no irreversible deletion. Quarantined bytes remain retained pending a separately approved deletion policy.
- PostgreSQL-backed tests and full CI verification remain required.
