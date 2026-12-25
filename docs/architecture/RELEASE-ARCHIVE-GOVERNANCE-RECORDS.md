# Release archive governance records (M1.10.9d.2)

This increment adds durable, append-only legal-hold and deletion-approval records for quarantined release archives. It does not add a deletion endpoint, storage deletion method, scheduler, worker, CLI command, or automatic hold/approval expiry.

## Persistence model

- **Legal holds** are scoped to one archive digest and are either archive-wide or tied to an explicit owner type and owner ID. A hold remains active until a separate release record is appended. There is no automatic expiry; absence of a release record means the hold remains active.
- **Approval requests** are opened only for an archive with a durable QUARANTINED GC claim. The request timestamp cannot predate quarantine.
- **Approvals** are immutable records tied to one request. PostgreSQL enforces one approval per authenticated subject per request. The requester is rejected as an approver, and approval time cannot predate quarantine or request creation.
- **Revocations** are separate immutable records. Active approval queries exclude revoked records. Revocation cannot predate the approval.
- **Idempotency** keys are persisted for hold creation, request creation and approval creation. Replays with the same key and same identity/scope return the original record; reusing a key with different input is rejected.
- **Governance events** are appended in the same database transaction as each hold, release, request, approval or revocation mutation. They retain record ID, event type, actor subject and timestamp, but not archive digests, owner IDs or free-form reasons.

The JDBC adapter serializes hold placement on the archive-object row, serializes approvals on the approval-request row, and uses unique constraints for one approval per subject/request. Hold release and approval revocation lock their parent records. The records and event rows are append-only by contract; production database grants should deny UPDATE and DELETE to the application role.

## Trust boundary and current limitations

ReleaseArchiveGovernanceStore is a persistence contract, not an authorization service. Its actor-subject parameters must be supplied by a trusted server-side caller from the authenticated principal. Do not expose these fields as caller-selectable identities in an HTTP request. The platform operator allowlist remains the authorization boundary for any future REST resource.

This increment does not implement a REST resource or a full governance workflow. In particular, it does not yet enforce role-based separation beyond requester exclusion and distinct authenticated subjects, define automatic approval expiry, or provide a deletion-request cancellation workflow. Approvals remain valid until explicitly revoked; legal holds remain active until explicitly released. The final deletion policy must consume only active records from this store and independently recheck them immediately before any future irreversible operation.

The persistence adapter is PostgreSQL-specific, consistent with the current durable archive GC store. PostgreSQL-backed tests are conditional on WAYANG_TEST_JDBC_URL; no claim is made here about a live database or production deployment.

## Safety boundary

Quarantined archive bytes remain retained. A positive policy evaluation still grants no storage capability. The final delete coordinator and per-backend conditional-delete conformance remain later roadmap phases and must not be implemented until ownership lifecycle, quarantine inventory, governance authorization, audit completeness and recovery guarantees are verified.
