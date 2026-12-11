# Release archive deletion policy gate (M1.10.9d)

This document defines the fail-closed policy boundary for a future irreversible deletion workflow. The implementation includes a pure policy evaluator and the durable governance-record persistence described in [Release Archive Governance Records](RELEASE-ARCHIVE-GOVERNANCE-RECORDS.md). It still does not delete bytes, expose a deletion endpoint, or run unattended work.

## Current ownership facts and gaps

The archive ledger has two tables: content-addressed objects and owner references. A reference is keyed by `owner_type`, `owner_id` and digest. GC eligibility checks the entire reference table, not a hard-coded allowlist, so unknown owner types continue to block claims.

The currently understood owner integration is:

| Owner type | Current lifecycle | Deletion-policy consequence |
|---|---|---|
| `release` | Created atomically with immutable release metadata. Retirement intentionally preserves the archive reference; it does not mean the bytes can be removed. | A retired release remains an owner until a separately approved archive-retention lifecycle releases that reference. |
| Any other owner type | The ledger can store it, but reconciliation does not yet know how to verify its owner record. | Treat it as unresolved. It still counts as a reference and blocks quarantine/deletion. No owner may be inferred absent. |

The current release-record retirement path releases Agent Package references, not the generated ZIP archive reference. Therefore, there is not yet a complete release-owner expiry policy or automated owner-reference release mechanism. A policy evaluator must not reinterpret retirement as archive deletion permission.

## Required deletion gates

The policy evaluator requires all of the following evidence:

1. **Complete ownership snapshot.** An incomplete or bounded/truncated snapshot is not evidence that no references remain.
2. **Durable quarantined state.** A live claim is insufficient. The quarantine timestamp must exist and cannot be in the future.
3. **Quarantine retention age.** The configured minimum age is measured from quarantine, not object creation, release retirement or claim creation.
4. **Zero owner references.** Every owner class must have explicitly released its reference. Unknown owner types count as references.
5. **No legal hold.** Holds must be checked against a durable, authoritative hold registry covering the archive and applicable owners/tenants.
6. **Verified quarantine bytes.** The quarantine inventory must prove the expected content-addressed object exists as a regular file and its bytes match the digest. Missing, corrupt, ambiguous or uninspected state blocks deletion.
7. **Complete audit trail.** Claim, quarantine, hold decisions and approval lifecycle must be auditable; missing audit evidence blocks deletion.
8. **Two-person approval.** At least two distinct authenticated approvers must approve after quarantine. The requester cannot approve their own request. Approvals must be valid at evaluation time.

The pure Java `ReleaseArchiveDeletionPolicy` in `wayang-api-core` evaluates these facts and returns deterministic blockers. It performs no I/O and grants no storage capability. The JDBC governance store now persists archive-wide/owner-scoped holds, explicit hold releases, approval requests, distinct-subject approvals, approval revocations and transactional governance events. The store is not an authorization service: actor subjects must come from a trusted authenticated principal. Callers must derive policy facts from complete trusted adapters; request parameters or caller-supplied booleans are not evidence.

## Decision flow

```mermaid
flowchart TD
    A[Quarantined archive] --> B{Ownership snapshot complete?}
    B -- No --> X[Block]
    B -- Yes --> C{Any owner references?}
    C -- Yes --> X
    C -- No --> D{Legal hold active?}
    D -- Yes --> X
    D -- No --> E{Quarantine age satisfied?}
    E -- No --> X
    E -- Yes --> F{Quarantine bytes verified?}
    F -- No --> X
    F -- Yes --> G{Audit trail complete?}
    G -- No --> X
    G -- Yes --> H{Two distinct post-quarantine approvals?}
    H -- No --> X
    H -- Yes --> I[Eligible for a separately authorized delete operation]
```

"Eligible" is a policy decision only. It is not a deletion command, storage authorization, or permission to bypass a later final check.

## Required implementation sequence before deletion exists

- **M1.10.9d.1 — Policy contract/evaluator:** implemented as a transport-neutral, side-effect-free evaluator with tests for every blocker and the two-person rule.
- **M1.10.9d.2 — Durable hold and approval records:** implemented in this increment. Holds are archive-wide or owner-scoped and remain active until explicitly released; approval requests require durable quarantine; requester self-approval is rejected; one approval per subject/request is enforced; revocations are append-only; idempotency and transactional governance events are persisted. Automatic expiry, role-based separation beyond requester exclusion, REST authorization/orchestration and cancellation remain open.
- **M1.10.9d.3 — Complete quarantine inventory and owner lifecycle:** inspect quarantine storage independently; implement explicit retention/release semantics for each owner type. In particular, decide and implement when retired release archive references may be removed. Unknown owner types remain deny-by-default.
- **M1.10.9d.4 — Final delete coordinator:** only after the prior gates are verified. It must re-lock the archive object and recheck zero references, legal holds, approval validity, quarantine age and digest immediately before a conditional no-follow storage deletion. It must have durable intent/completion audit and crash recovery; ambiguous storage state must stop for operator recovery, never be guessed.
- **M1.10.9d.5 — Backend conformance:** each storage backend must prove conditional, no-follow deletion semantics and crash behavior. Filesystem hard-link behavior does not define S3/object-store semantics.

## Operational prohibition

Although durable hold and approval records now exist, there is still no permanent deletion endpoint, scheduler, worker, CLI command or direct storage-delete method. Quarantined bytes remain retained. A green full CI baseline and PostgreSQL-backed concurrency/recovery tests are required before enabling any irreversible path.
