# Release archive quarantine protocol (M1.10.9b)

This increment adds a final-check coordinator and a filesystem quarantine primitive. M1.10.9d.3 adds a separate bounded, read-only quarantine inventory and retention-gated release of retired release-owner references. It still does not add a scheduler or irreversible deletion.

## Ordering and concurrency

```mermaid
sequenceDiagram
    participant GC as GC worker
    participant DB as PostgreSQL
    participant FS as Archive filesystem
    participant Writer as Release writer
    GC->>DB: Lock archive object row FOR UPDATE
    GC->>DB: Verify claim token/state and zero owner references
    Note over DB,Writer: Release retention locks the same object row
    GC->>FS: Create quarantine name without replacement
    FS-->>GC: Verify SHA-256 at quarantine name
    GC->>FS: Remove active name after verified quarantine link
    GC->>DB: Mark claim QUARANTINED
    GC->>DB: Commit
```

The coordinator holds the archive-object row lock from the final complete-reference-table check through the filesystem operation and claim-state update. Release retention uses the same lock and rejects any existing claim. A new reference cannot commit between the final check and quarantine.

## Filesystem operation

The adapter uses `Files.createLink` as the no-replace publication primitive. Active and quarantine roots must reside on the same filesystem. It verifies that source and target are regular non-symlink files with the expected SHA-256. Only after a verified quarantine link exists does it unlink the active name.

This recoverable two-name protocol handles crashes:
- Before link creation: retry from the active path.
- After link creation, before active unlink: retry verifies both names and removes the active name.
- After active unlink, before DB commit: the durable claim remains CLAIMED; recovery finds the quarantine object and retries the idempotent operation.
- Existing target: never replaced; its digest must match.
- Missing both names, symlink path, non-regular file or digest mismatch: fail closed and retain the claim.

The source-relative path is supplied only by a trusted archive-store adapter. HTTP callers must never choose it.

## Operational constraints

- Hard links may be unsupported or unavailable across filesystems. The operation then fails without deleting the source; other storage backends need equivalent conditional no-replace semantics.
- Keep quarantine storage on the same filesystem as active storage.
- Use the coordinator for the state transition; do not separately call `markQuarantined`.
- Quarantined bytes remain intact. This is not deletion authorization.
- The independent quarantine inventory verifies the digest-addressed quarantine layout, rejects symlink entries, and reports missing, corrupt, unexpected, unclaimed and interrupted-claim states. An incomplete scan never proves absence.
- The quarantine storage adapter rejects symlinked active/quarantine roots and quarantine-prefix directories before creating the quarantine link.
- Claims do not auto-expire. Recovery reuses the same claim token.
