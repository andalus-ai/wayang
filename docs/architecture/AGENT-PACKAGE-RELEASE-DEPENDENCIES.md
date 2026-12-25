# Agent Package Dependencies in Generated Releases

> Status: M1.10.2 implementation boundary. The declaration and resolution contract is implemented in the Agent Package module; release export wiring, lockfile serialization, durable release records and release-owned retention remain subsequent increments.

## Definition declaration

A published definition may declare an optional top-level agentPackageDependencies array. Each entry has exactly these fields:

```json
{
  "agentPackageDependencies": [
    {
      "alias": "invoice-classifier",
      "installationId": "invoice-classifier-install",
      "packageId": "acme:invoice-classifier",
      "versionRange": "^2.1",
      "interfaceId": "invoice-classifier.invoke.v1"
    }
  ]
}
```

- alias is the stable name used by the definition's invocation binding.
- installationId selects one project installation; a package name is never used as an ambiguous lookup.
- packageId and versionRange constrain the expected package identity.
- interfaceId identifies the invocation contract expected by the published definition.
- Unknown fields, missing values, duplicate aliases and malformed arrays are rejected.
- The field is outside AgentSpec; existing agent invocation documents remain source-compatible.
- Wayang validates the declaration when saving/publishing, but strips it from executable process/agent models; workspace export preserves it for release planning, and ReleaseBundle strips it before runtime compilation.

## Resolution contract

AgentPackageReleaseDependencyResolver accepts only explicit declarations and a tenant/project-scoped installed-agent snapshot. It:

1. Rejects installations from another tenant or project.
2. Resolves by exact installation ID and checks package identity and the declared SemVer range.
3. Requires a verification receipt and an operator-supplied current-trust policy. The policy is the integration point for current key/publisher revocation checks; a historical receipt alone is not treated as current authorization.
4. Checks the root and every transitive locked coordinate against AgentPackageArtifactCatalog, including exact SHA-256 equality.
5. Produces a deterministic, immutable release-lock value and canonical SHA-256 digest.

The resolver does not query a network, download or install packages, execute code, grant permissions, deploy agents or retain artifacts. Callers must authorize the tenant/project before invoking it.

## M1.10.3 release export integration

The release planner now supports an opt-in integration configured through ReleaseService.withAgentPackageDependencyResolution(installedAgentStore, artifactCatalog, trustPolicy).

- It scans only published definition documents already selected for the release.
- It qualifies dependency aliases by definition kind and ID, since aliases are local to each definition.
- It reads installations through the tenant/project-scoped InstalledAgentStore.list(tenantId, projectId).
- It resolves exact installation locks and verifies all root/transitive coordinates against the immutable artifact catalog.
- It adds agentPackageLock to the workspace bundle and recomputes the bundle SHA-256/HMAC before passing the bundle to the publisher.
- The publisher emits src/main/resources/wayang/agent-packages.lock.json and records its digest in wayang/release.json.

When declarations are present but the release service has not been configured with the installed-agent store, artifact catalog and current-trust policy, release generation fails closed. Releases without declarations preserve their previous behavior.

The Maven src/main/resources/wayang/artifact-lock.json is still generated independently and is not modified by this feature.

Durable release records and release-owned reference retention are not part of this increment.

## M1.10.4 durable release records and retention

When the REST runtime has a configured JDBC DataSource, ReleaseConfig installs a JdbcReleaseRecordStore. A successful release (not a plan request) creates a fresh immutable release ID and persists:

- tenant and project scope, release ID, artifact ID and version;
- source workspace bundle SHA-256 and generated ZIP SHA-256;
- Agent Package lock digest (when present) and Maven artifact lock digest;
- public signature algorithm, key ID and signature (when configured);
- creator and creation time.

The release record stores archive identity/digests, not ZIP bytes. A separate content-addressed archive store owns the ZIP object. The release ID is returned in the X-Wayang-Release-Id response header.

The JDBC store writes the release record and all exact Agent Package references under owner type release in one database transaction. Every package coordinate is checked against the immutable artifact catalog, including its SHA-256. A missing or mismatched coordinate rolls back the record and every reference inserted by that attempt.

Replaying the same release ID is idempotent only when the complete immutable record and its exact package-reference set match. Reusing the identity with different metadata or dependencies fails. The reference owner ID is a SHA-256 of tenant, project and release ID, preventing cross-tenant/project collisions.

ReleaseService.plan(...) remains side-effect free. ReleaseService.release(...) persists metadata when a durable store is configured. The REST bootstrap wires the JDBC record store whenever a DataSource is available; embedded callers can supply an alternative ReleaseRecordStore.

Project deletion must not release a release owner's references.

## M1.10.5 release history and retirement

The REST API exposes tenant/project-scoped release history at GET /api/v1/projects/{projectId}/releases?limit=50. The response includes immutable release metadata and retirement state. It requires project read access and enforces a bounded limit of 1–500.

An explicit POST /api/v1/projects/{projectId}/releases/{releaseId}/retire operation requires project write access. Retirement is a separate, monotonic lifecycle event: the immutable release record remains in history, while only the matching release owner rows are deleted from the Agent Package reference ledger in the same transaction as the retirement event. Repeated retirement preserves the first actor/time and is idempotent. Missing or cross-tenant/project release IDs are not found.

Project deletion does not retire releases or release their references. A retired release cannot reacquire references through a replay. Artifacts remain protected if any independent owner (for example, an installed agent) still references them.

The release record store remains metadata-only. M1.10.6 adds a separate immutable content-addressed filesystem archive store and an authorized download endpoint. Retired releases remain visible in history but cannot be downloaded. Archive objects are not deleted on retirement; ownership-aware archive garbage collection remains a separate increment.

## M1.10.6 content-addressed release archives and downloads

The REST runtime configures a filesystem ReleaseArchiveStore alongside the JDBC release record store when a DataSource is available.

- ZIP bytes are stored under their SHA-256 digest using a two-level digest directory layout.
- Writes validate the caller-supplied digest, snapshot the byte array, force a temporary file, and publish with an atomic no-replace hard link. Existing objects are verified and never overwritten.
- Reads are size-bounded and re-hash the object before returning bytes. A corrupted object is treated as a server-side integrity failure.
- The default directory is ./data/wayang/releases; production deployments should set wayang.release.archive-directory to a persistent volume. wayang.release.archive-max-bytes defaults to 256 MiB.
- The release endpoint stores the blob before committing the release record. If the DB transaction fails after blob publication, an unreferenced immutable blob can remain; it is safe and is not deleted automatically.
- GET /api/v1/projects/{projectId}/releases/{releaseId}/download requires project read access, verifies the stored ZIP against the immutable release digest, and returns signature headers when an Ed25519 signature was recorded.
- Retired releases cannot be downloaded. Retirement does not delete archive bytes.

The first backend is local filesystem only. S3/object storage and replicated storage remain future work. Archive reference accounting is implemented by M1.10.7; reconciliation is specified by M1.10.8. Archive GC must not be added until all release/archive ownership classes and an atomic claim/final-check protocol exist.

## M1.10.7 release archive ownership ledger

The JDBC release-record transaction registers the ZIP digest in wayang_release_archive_object and retains it in wayang_release_archive_reference under the stable release owner identity. The object row is content-addressed and shared by multiple releases with identical ZIP bytes; each release has its own owner reference.

- Release metadata, Agent Package references, archive object registration and the release's archive reference commit in one database transaction.
- Schema initialization backfills archive objects and release-owner references for release records created before this ledger existed.
- The archive owner key is the canonical tenant/project/release tuple, so legacy releases are retained without requiring a database-specific digest extension.
- Replaying the same release ID is idempotent and verifies the complete one-digest archive reference set; it does not silently repair a missing or changed reference.
- The archive reference survives release retirement. Retirement currently blocks downloads and releases Agent Package dependency references, but it does not delete archive bytes or release the archive owner.
- The ledger is metadata/ownership bookkeeping only. It does not prove that the filesystem object exists; downloads still verify the actual bytes against the release record digest.
- A failed database commit after filesystem publication can leave an unreferenced immutable file. Such files are not deleted automatically.
- No archive deletion, owner release, orphan reconciliation or garbage collector is implemented.

**Status:** merged in PR #963. Its merge-commit CI run did not complete the Wayang Java/Core build because of an unrelated wayang-rag compile error; a later main-branch run has progressed past that compile point but still has unrelated test/analyzer failures. The archive-ledger changes must not be described as fully CI-verified until a run reaches and passes their tests, including PostgreSQL integration tests with WAYANG_TEST_JDBC_URL configured.

The reference ledger is intentionally introduced before deletion. Future purge/GC must define every owner class, verify storage availability and integrity, and use an atomic claim/final-check protocol so a concurrent retain cannot race with object deletion. Retired release history alone is not a sufficient deletion policy.

## M1.10.8 read-only release archive reconciliation — design

See [Release Archive Reconciliation](RELEASE-ARCHIVE-RECONCILIATION.md).

This increment compares the PostgreSQL archive object/reference ledger with the configured filesystem object inventory. It verifies bytes against their SHA-256 paths and reports referenced-missing, referenced-corrupt, unreferenced-ledger, untracked-filesystem, orphan-owner-reference and unexpected-entry findings.

The first implementation is report-only: bounded traversal and reads, no symlink following, no filesystem or database mutations, explicit incomplete results when limits are reached, and operator-only access with audit logging. A scan is observational rather than an atomic snapshot; its findings are not deletion authorization.

M1.10.9 must separately define owner lifecycle, retention, repeated-observation grace periods, atomic claim/final-check, quarantine/recovery and conditional deletion. No archive GC is authorized by M1.10.8.

## Deliberate boundaries

- Installed packages not explicitly declared are excluded.
- The existing wayang-artifact-lock.json Maven module lock is unchanged.
- Existing AgentPackageLock remains the installation-time exact dependency lock.
- The release-lock model currently preserves the root alias and flattened transitive coordinates from the installation lock. Parent-edge provenance and a portable JSON lockfile format are a separate follow-up.
- Wiring declarations into the generated workspace bundle and release planner, durable release records, transactional release owner references, release history and retirement are not implemented by this increment.
