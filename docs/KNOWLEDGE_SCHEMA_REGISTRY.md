# Knowledge schema registry

**Status:** the provider-neutral process-local registry and additive compatibility checker are implemented in `wayang-rag`. This increment adds a separate tenant-scoped registry contract and PostgreSQL adapter in `wayang-store-jdbc`. The legacy `KnowledgeSchemaRegistry` remains unchanged for compatibility; it is not a tenant authorization boundary.

## Purpose

A `KnowledgeSchema` is an explicit allow-list for entity types and directed relationship predicates. A schema is identified by `schemaId + version`. Once registered, that exact version is immutable.

The registry does not infer ontologies, select an active version, migrate graph data, or silently upgrade a workflow. Callers must select an exact schema version and pass it to the candidate validator.

## Contracts

- `KnowledgeSchemaRegistry`: existing provider-neutral process-local register/find/list-versions SPI.
- `InMemoryKnowledgeSchemaRegistry`: bounded process-local implementation for tests and development; default capacity is 1,000 versions.
- `TenantKnowledgeSchemaRegistry`: tenant-explicit SPI. Every operation requires tenant ID; it has no global lookup or implicit latest operation.
- `JdbcKnowledgeSchemaRegistry`: PostgreSQL implementation of the tenant-scoped SPI, supplied with a caller-managed `DataSource`.
- `KnowledgeSchemaCompatibility`: conservative additive-compatibility check between versions of the same schema.

The JDBC adapter stores canonical schema JSON and a SHA-256 content digest. Its primary key is `(tenant_id, schema_id, schema_version)`. Registration uses an atomic insert-on-conflict operation, then compares the persisted digest. Identical concurrent registrations are idempotent; conflicting content for the same tenant/key is rejected. The same schema ID/version may contain different definitions in different tenants.

## PostgreSQL setup

`JdbcSchema.apply(dataSource)` now also applies `wayang/schema-knowledge-schema-registry.sql`. The migration is idempotent and creates the immutable version table and lookup index. The JDBC module does not bundle a production PostgreSQL driver; deployments supply one.

Integration tests use the existing `WAYANG_TEST_JDBC_URL` convention. When that variable is absent, the tests return without opening a database. Run them against an isolated PostgreSQL database before production use.

## Compatibility policy

A candidate version is considered additive when it retains every previous entity type, relationship predicate, and allowed source/target endpoint type. New types and predicates may be added. Removing or narrowing existing definitions is breaking. The checker does not infer semantic equivalence, validate graph-data migrations, or interpret version strings as SemVer.

A compatible result is not automatic approval to activate a schema. Deployments must still review policy, data migration, extraction behavior and operational impact.

## Security and operational boundaries

- The JDBC adapter requires an explicit tenant on every operation; blank or missing tenant IDs are rejected.
- Tenant identity must come from the authenticated server-side execution context. Never trust a workflow input or user-editable node field as the tenant authority.
- The adapter is a storage boundary, not an authorization system. The caller must authorize the tenant before invoking it; database credentials and row-level security should be configured according to deployment policy.
- The legacy unscoped `KnowledgeSchemaRegistry` must not be used for cross-tenant data.
- No implicit "latest" lookup exists. Governance maintains an explicit active-version pointer, but graph ingestion must continue to pin an exact schema version in workflow/deployment configuration.
- Migration plans and data backfills remain separate operational work. Publication, activation, rollback and audit history are provided by the governance service and its durable store.
- Do not store secrets or executable expressions in schema definitions.


## Tenant-bound graph ingestion

For multi-tenant deployments, construct the knowledge extension with
`KnowledgeExtension.withTenantSchemaRegistry(..., TenantKnowledgeSchemaRegistry)`.
This publishes `graph-ingest` with tenant-aware exact-version resolution. The
connector reads the tenant only from `config["wayang.tenant"]`, which
`ServiceHandler` supplies for connectors declaring `tenantScoped() == true`.
It does not read a tenant from node properties or connector inputs.

The runtime integration must establish `wayang.tenant` from authenticated
server-side run context and overwrite/remove any caller-provided value before
dispatch. In particular, a multi-tenant production adapter must not treat
arbitrary workflow variables as an authenticated identity. The lightweight
`ReferenceEngine` is a local semantics/test engine, not an authentication
boundary. Missing tenant context and schema versions not registered for that
tenant fail before extraction or graph writes.

The older `KnowledgeExtension` constructor accepting the unscoped
`KnowledgeSchemaRegistry` remains for compatibility and single-tenant/local
deployments. Do not use that constructor for multi-tenant graph ingestion.
The tenant-aware connector performs tenant namespace isolation; it does not
replace application-level authorization to invoke graph ingestion or to
administer schema definitions. Schema registration should remain a privileged
control-plane operation, not a workflow node operation.


## Phase 13H — Tenant schema governance

The governance layer is separate from the immutable version registry. It does not modify a registered schema or introduce an implicit "latest" lookup.

- `KnowledgeSchemaGovernanceService` publishes only an exact version already registered in the same tenant. The first publication has no compatibility base; every later publication must name an already-published base version.
- Publication is rejected when the conservative compatibility checker finds a removal or narrowing. This is a gate, not a substitute for human review or a data migration plan.
- Activation is explicit and accepts an expected generation. A stale update is rejected so two control-plane writers cannot silently overwrite each other.
- Rollback is an explicit activation of an older published version. Deactivation clears the active pointer; it does not delete a publication or schema version.
- Every successful publication, activation and deactivation appends an event with tenant, actor, reason, timestamp, previous/target version and generation.
- The in-memory store is a bounded reference implementation for tests and local development only. It is not durable, distributed, or an authorization system.

Production deployments need a durable governance-store adapter, authenticated control-plane authorization, retention and audit export policy, and an operational migration/approval workflow. The durable PostgreSQL adapter and authenticated REST control-plane are implemented in later phases below. Runtime graph ingestion continues to resolve the exact schema ID/version pinned by the workflow; the active pointer is a control-plane convenience, never an execution fallback.


## Phase 13I — Durable PostgreSQL governance store

`JdbcTenantKnowledgeSchemaGovernanceStore` implements the provider-neutral
`TenantKnowledgeSchemaGovernanceStore` SPI. It persists immutable publication
records, the active-version pointer and append-only governance events in
PostgreSQL. Apply the schema with `JdbcSchema.apply(dataSource)`; the JDBC
module does not bundle a production database driver.

The store serializes writes for each tenant/schema using a scope row selected
with `FOR UPDATE`. Publication checks and inserts, activation generation
checks and pointer updates, and their audit events run in one database
transaction. The active-version foreign key points only to a published
version, and publication foreign keys point to the tenant-scoped immutable
schema registry. A unique tenant/schema scope and composite keys prevent
cross-tenant references.

The adapter uses database event sequence order for history, not client clock
ordering. Event timestamps are retained as epoch milliseconds for consistency
with the existing JDBC schema conventions. Integration tests use
`WAYANG_TEST_JDBC_URL` and verify persistence across adapter instances,
tenant isolation, stale-generation rejection, rollback, idempotent publication
and audit history.

The adapter is a persistence boundary, not an authorization system. The
application must authorize the tenant and the actor before calling governance
operations. Database credentials and row-level security remain deployment
responsibilities. This increment does not add REST endpoints or grant schema
publication rights to workflow nodes.


## Phase 13J — Authenticated governance API

The REST application now exposes the tenant schema registry and governance lifecycle through `KnowledgeSchemaGovernanceResource`. The API is available only when `wayang.store=jdbc` is configured with the PostgreSQL datasource; the default process-local memory profile deliberately returns `503 Service Unavailable` rather than presenting ephemeral approvals as durable governance.

All routes require authenticated, tenant-scoped permissions. The initial implementation used tenant-wide `ADMIN`; Phase 13K replaces that coarse gate with dedicated schema permissions. Tenant and actor identity remain derived from the authenticated `Principal`, not request data.

The tenant and actor are never accepted from request bodies or query parameters. Every operation resolves the authenticated `Principal`; the tenant comes from that principal and the actor is its authenticated user ID. The service is called with those trusted values, and every database operation remains tenant-scoped.

Routes (all under `/api/v1/knowledge/schemas/{schemaId}`):

- `POST /versions` — register an immutable version.
- `GET /versions` and `GET /versions/{version}` — list or retrieve exact versions.
- `POST /versions/{version}/publish` — publish an exact registered version with an optional explicit compatibility base and required reason.
- `GET /publications` — list publication records.
- `GET /activation` — read the active version and optimistic generation.
- `POST /versions/{version}/activate` — activate a published version with expected generation and reason.
- `DELETE /activation` — deactivate with expected generation and reason.
- `GET /history?limit=100` — read bounded governance history.

The active pointer remains a control-plane convenience only. Workflow graph ingestion must continue resolving the exact schema ID/version pinned in its trusted runtime configuration; no API operation changes a published workflow's schema selection implicitly. This API does not grant schema administration to workflow nodes or accept caller-selected tenant/actor identity.


## Phase 13K — Fine-grained schema governance permissions

The governance REST API enforces these tenant-scoped capabilities independently:

| Permission | Allowed operations |
|---|---|
| `KNOWLEDGE_SCHEMA_READ` | List and retrieve versions, publications, activation state and audit history |
| `KNOWLEDGE_SCHEMA_REGISTER` | Register an immutable schema version |
| `KNOWLEDGE_SCHEMA_PUBLISH` | Publish an exact registered version with a compatibility base |
| `KNOWLEDGE_SCHEMA_ACTIVATE` | Activate or deactivate a published version; rollback is an explicit activation |

Numu permission codes are stable and derived as:

- `wayang.knowledge.schema.read`
- `wayang.knowledge.schema.register`
- `wayang.knowledge.schema.publish`
- `wayang.knowledge.schema.activate`

The existing `wayang.admin` grant continues to imply every permission. The built-in `VIEWER`, `OPERATOR` and `DESIGNER` roles receive schema read access only; they do not receive registration, publication or activation rights by default. Tenant administrators can grant the four capabilities independently through Numu. In JWT mode, the principal resolver also accepts the explicitly configured wayang.auth.permission-claim array; absent claims grant no explicit permissions. Local mode remains a single-operator administrator mode.

Registration, publication and activation are separate capabilities. A principal allowed to register cannot publish; a principal may hold both publication and activation grants, but the distinct-actor policy prevents that same identity from activating its own publication. Read access does not imply any mutation permission. All checks are tenant-wide and fail closed; project-scoped grants do not satisfy these tenant-level governance operations.

The API does not introduce a second authorization engine or accept roles, permissions, tenant IDs or actor IDs from the request. Numu remains the source of fine-grained grants in Numu mode; JWT role mapping and local single-operator authentication retain their existing trust boundaries.


## Separation of duties

Schema publication and activation remain separate capabilities. In addition, the governance service enforces a distinct-actor rule by default: the authenticated actor who activates a published schema version must differ from the actor recorded as its publisher. Deactivation applies the same check to the currently active version. This prevents one identity with both permissions from publishing and immediately promoting its own version.

The REST runtime setting is `wayang.knowledge.schema.governance.require-distinct-actors` (default `true`). Keep it enabled for shared/production deployments. Setting it to `false` is an explicit compatibility escape hatch for single-operator development environments, not a substitute for production approval controls. The check uses the authenticated principal identity, never a request-supplied actor. It is independent of JWT/Numu role mapping and applies equally to every authentication mode.

This is a separation-of-duties control, not a full multi-stage approval workflow: it does not yet model approval requests, multiple approvers, expiry, quorum, or approval revocation. Those should be introduced as a separate durable governance lifecycle if required.


## Phase 13N — Tenant-bound schema approval lifecycle contracts

The provider-neutral wayang-rag module now defines an explicit approval-request lifecycle, separate from publication and activation:

- A request is bound to one exact (tenant, schema ID, schema version) and a deterministic SHA-256 fingerprint of the registered schema content. It does not resolve latest or follow an active pointer.
- Approval policy declares a quorum (1–20 distinct approvals). The secure default is two approvals; a single-approver policy is available for controlled environments.
- Decisions are immutable per actor. The requester cannot approve or reject their own request. A rejection is terminal; the request becomes approved only after the configured approval quorum is reached.
- Requests have an explicit expiry. Expired requests cannot receive decisions. Pending or approved requests can be explicitly revoked; terminal states cannot be silently reopened.
- Tenant identity is an explicit argument to every store operation. The store SPI is not an authorization boundary; callers must derive tenant and actor from authenticated server-side context.

TenantKnowledgeSchemaApprovalStore is the persistence contract. InMemoryTenantKnowledgeSchemaApprovalStore is a bounded, synchronized reference implementation for tests and local development only. It is not durable or distributed. KnowledgeSchemaApprovalService verifies that the exact schema version exists in the tenant registry and computes the content fingerprint before creating a request.

This phase does not yet provide a PostgreSQL adapter, REST endpoints/permission codes, durable append-only approval-event history, or an atomic approval-to-publication operation. An approved request is not itself a publication and cannot activate a schema. Those controls must be implemented before this lifecycle is exposed as production governance. The next increment should add transactional PostgreSQL persistence and immutable decision/revocation/expiry events; a later integration must make publication conditional on the exact approved request and digest in one transaction.


## Phase 13O — Durable PostgreSQL approval store

`JdbcTenantKnowledgeSchemaApprovalStore` implements `TenantKnowledgeSchemaApprovalStore` in `wayang-store-jdbc`. `JdbcSchema.apply(dataSource)` applies `wayang/schema-knowledge-schema-approval.sql` after the tenant schema registry and governance tables.

The adapter persists:
- Approval request identity, exact tenant/schema/version, schema content digest, requester, reason, quorum, creation/expiry and status.
- One immutable decision per actor, enforced by the composite primary key `(tenant_id, request_id, actor)`.
- Append-only request, decision, expiry and revocation lifecycle events, ordered by a database sequence.

Each decision/revoke/expiry operation locks the tenant/request row with `SELECT ... FOR UPDATE`. The decision row, request status transition and audit event commit in one transaction. Concurrent approvers therefore observe the same serialized status; once quorum is reached, later decisions cannot change the result. An identical retry by an actor returns the already-recorded state; a conflicting retry is rejected.

Creation verifies that the supplied digest exactly matches `content_sha256` on the tenant's immutable schema registry row, in the same transaction. `KnowledgeSchemaFingerprint` is the shared canonical JSON SHA-256 implementation used by the registry and approval service. A request cannot be created with a forged digest, an unregistered tenant/schema version, a pre-approved status or pre-populated decisions. Request creation and its first audit event are atomic.

The adapter is tenant-scoped storage, not an authorization system. API callers must continue deriving tenant and actor from authenticated server-side context. The event table is append-only through this adapter; production database roles should deny direct UPDATE/DELETE on decision and event tables.

Integration tests use `WAYANG_TEST_JDBC_URL` and cover persistence across adapter instances, digest matching, tenant isolation, requester separation, idempotent decision retries, quorum under concurrent approvers, expiry and audit history. If the variable is absent, the tests return without opening a database; run them against an isolated PostgreSQL instance to verify database behavior.

This phase does not expose REST endpoints and does not yet make publication conditional on approval in one transaction. The next phase must atomically consume an approved request while publishing the exact schema version and rechecking the exact digest; a status check followed by a separate publication call is not sufficient.


## Phase 13P — Atomic approval-to-publication

The authenticated control-plane now requires a tenant-scoped approval request to publish a schema version. The REST publication operation accepts an `approvalRequestId`; it no longer calls the legacy direct-publication service method. Approval request creation and decision routes derive tenant and actor exclusively from the authenticated `Principal`.

New tenant-wide capabilities:
- `KNOWLEDGE_SCHEMA_REQUEST_APPROVAL` — create an approval request for one exact registered version.
- `KNOWLEDGE_SCHEMA_APPROVE` — record an immutable approve/reject decision.
- Existing `KNOWLEDGE_SCHEMA_PUBLISH` — publish using an approved request.
- Existing `KNOWLEDGE_SCHEMA_READ` — inspect an exact request and its audit history.

The stable Numu codes are `wayang.knowledge.schema.request.approval` and `wayang.knowledge.schema.approve`. The existing JWT permission-claim parser accepts these enum values through its fail-closed allow-list. Neither new permission is granted to VIEWER, OPERATOR or DESIGNER by default; ADMIN continues to receive all capabilities.

`TenantKnowledgeSchemaGovernanceStore.publishApproved(publication, approval)` is the atomic persistence boundary. The PostgreSQL implementation locks the tenant/schema governance scope and exact approval request, reloads the persisted decisions, checks quorum and independent actors, rechecks the schema registry digest, inserts the publication and governance event, changes the request state from `APPROVED` to `PUBLISHED`, and appends the approval lifecycle event in one transaction. Any failure rolls all of those writes back. The request is single-use; an identical retry is idempotent, while reuse for another publication is rejected.

The approval request is bound to the exact tenant, schema ID, version and canonical SHA-256 digest. The publisher must differ from the requester and every approver. The JDBC adapter does not trust the caller's in-memory approval snapshot: it locks and re-reads the persisted request and decision rows before writing. The database remains the final concurrency and integrity boundary.

The reference in-memory governance store models single-use consumption for local tests, but it cannot provide cross-store transactional durability. Production REST governance remains JDBC-only. The old direct `publish` SPI method remains for trusted internal/bootstrap compatibility; it is not exposed by the authenticated REST publication route and must not be used for user-initiated governance.

Routes under `/api/v1/knowledge/schemas/{schemaId}`:
- `POST /versions/{version}/approval-requests` — request publication approval with a required expiry.
- `GET /approval-requests/{requestId}` — retrieve an exact request.
- `POST /approval-requests/{requestId}/decisions` — record an approve/reject decision.
- `GET /approval-requests/{requestId}/history` — inspect bounded approval audit history.
- `POST /versions/{version}/publish` — requires `approvalRequestId` and consumes that approval atomically.

This phase does not yet add approval revocation through the REST API, delegated approval policy administration, or multi-stage/quorum policy configuration. The secure default quorum remains two distinct approvers. The request's creator and the publisher are separate actors, and approvers cannot publish the request they approved.


## Phase 13Q — Configurable approval policy and controlled revocation

Approval policy is now deployment-configurable without introducing a second policy or identity engine:

- `wayang.knowledge.schema.approval.required-approvals` sets the number of distinct approvals required (1–20; default 2).
- `wayang.knowledge.schema.approval.maximum-lifetime-days` caps the requested expiry window (1–365 days; default 30). Requests outside the configured window are rejected before persistence.
- The policy is captured in each request's immutable `requiredApprovals` and `expiresAt` fields. Changing configuration therefore affects new requests only; it does not silently rewrite in-flight approvals.
- `DELETE /api/v1/knowledge/schemas/{schemaId}/approval-requests/{requestId}` explicitly revokes a pending or approved request. The reason is mandatory, and the actor is derived from the authenticated principal.
- Revocation requires the separate tenant-wide `KNOWLEDGE_SCHEMA_REVOKE_APPROVAL` permission (`wayang.knowledge.schema.revoke.approval`). It is not granted to VIEWER, OPERATOR or DESIGNER by default; ADMIN continues to receive it. JWT explicit permission claims and Numu use the same stable permission enum/code.
- Revocation and its immutable lifecycle event are persisted in the same JDBC transaction. A published, rejected, revoked or expired request cannot be reopened through this endpoint.

The approval store already implements transactional revoke and audit behavior; this phase exposes it through a dedicated capability and makes quorum/expiry policy explicit. Revocation does not unpublish a schema version and cannot reverse a completed publication. A separate publication withdrawal/deprecation lifecycle would need its own governed operation and audit semantics.


## Phase 13R — Tenant-scoped, versioned approval policies

Approval settings are now governed per tenant instead of relying only on deployment-wide quorum and expiry values.

- `TenantKnowledgeSchemaApprovalPolicyStore` is the provider-neutral policy registry SPI. The in-memory implementation is bounded and intended for tests/local development; the JDBC implementation is the production persistence adapter.
- Each tenant has immutable, monotonically increasing policy revisions. Creating a revision and switching the active pointer happen atomically. Older revisions remain queryable and are never edited or deleted through this API.
- A policy revision contains quorum, maximum request lifetime and an optional explicit set of eligible approver actor IDs. An empty eligible set means any authenticated actor with the approval permission may decide; a non-empty set is an allow-list and must contain at least the quorum.
- Every approval request snapshots the exact policy version and digest, quorum, expiry and eligible-approver set. Changing the tenant's active policy affects only requests created afterward. Decisions enforce the request's captured allow-list, not the current policy.
- If a tenant has no policy when its first approval request is created, the service atomically bootstraps revision 1 from the configured secure defaults. Tenant administrators can then create a new active revision.
- Tenant identity and policy author are derived from the authenticated principal at the REST boundary. The new tenant-wide `KNOWLEDGE_SCHEMA_POLICY_MANAGE` capability maps to `wayang.knowledge.schema.policy.manage`; it is not granted to VIEWER, OPERATOR or DESIGNER by default. Existing `KNOWLEDGE_SCHEMA_READ` permits reading active policy and policy history.
- Routes: `GET /api/v1/knowledge/schema-approval-policy`, `GET /api/v1/knowledge/schema-approval-policy/history`, and `POST /api/v1/knowledge/schema-approval-policy`. The POST creates and activates the next immutable revision and requires a reason.
- PostgreSQL persists policy revisions, eligible approvers, active pointer/generation and append-only create/activation events. Approval request rows pin the policy revision/digest and an independent eligible-approver snapshot.

Policy eligibility is an additional restriction layered on the existing Wayang permission check; it does not grant `KNOWLEDGE_SCHEMA_APPROVE` to anyone. Numu/JWT authorization remains the source of capability grants. Existing requests retain their previous quorum and eligible set even after a new policy is activated.


## Phase 13S — Optimistic concurrency for tenant approval policy changes

Tenant policy revisions now require an explicit expected generation when an administrator creates and activates the next revision.

- The policy store exposes a tenant policy state containing the active policy (when configured) and a monotonically increasing generation. An unconfigured tenant reports generation `0` and no active policy.
- `POST /api/v1/knowledge/schema-approval-policy` requires `expectedGeneration` in addition to quorum, maximum lifetime, eligible approvers and reason.
- The request succeeds only when `expectedGeneration` equals the current tenant generation. The revision insert, active-pointer update, generation increment and activation audit event remain in one transaction.
- A stale generation returns HTTP `409 Conflict`; the administrator must reload policy state and explicitly reconcile before retrying. The server never silently applies a stale form over a newer policy.
- The response returns the resulting policy state and generation so clients can use it as the expected generation for the next edit.
- The in-memory reference store enforces the same compare-and-set contract under synchronization. The PostgreSQL adapter locks the tenant state row before checking and incrementing the generation.

This is optimistic concurrency control, not a policy rollback feature. Policy revisions remain immutable; a correction is another revision based on the latest generation. Existing approval requests continue to use their pinned policy version and digest.
