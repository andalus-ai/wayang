# Agent Package Artifact Repository

> Status: M1.9 content-addressed filesystem storage and JDBC coordinate catalog, plus M1.10 owner-reference accounting and grace-period candidate selection. This is an artifact byte store and immutable package-coordinate index, not a marketplace, installer, permission grant service, or deployment controller.

## Responsibilities and boundaries

The repository stores an Agent Package archive only after AgentPackageArtifactVerifier has accepted the archive and publisher signature. The store independently snapshots and hashes the supplied bytes and requires the digest to equal the verifier-produced VerifiedArtifact.archiveSha256() value.

- AgentPackageArtifactStore is the storage contract.
- FileSystemAgentPackageArtifactStore is the initial local backend.
- Objects are addressed by the full SHA-256 digest.
- (packageId, version) coordinates are immutable and map to exactly one digest.
- Duplicate upload of the same bytes and coordinate is idempotent.
- Reusing a coordinate for different bytes is rejected.
- Reads re-hash the bytes and fail closed on corruption.
- Package IDs and versions never become filesystem path segments; the coordinate index filename is a SHA-256 hash of the coordinate.
- Writes use bounded input, same-directory temporary files, forced file contents and atomic moves. The repository filesystem must support atomic moves.

The configured repository root must be writable only by the Wayang service account. Tenant/project authorization belongs to the API/catalog boundary and must be checked before exposing artifact references or bytes. A content digest is an integrity address, not an authorization token or trust proof.

## Layout

```text
WAYANG_AGENT_ARTIFACTS_DIR/
  objects/
    ab/
      ab...<64-hex-sha256>.zip
  coordinates/
    <sha256(packageId + newline + version)>.ref
  locks/
    <sha256(packageId + newline + version)>.lock
```

The coordinate index contains the full lowercase SHA-256 digest. Object retrieval verifies that the stored bytes still hash to that digest. The lock file serializes concurrent writers for a coordinate across processes; a competing writer receives a retryable conflict rather than silently rebinding the version.

## Configuration

- WAYANG_AGENT_ARTIFACTS_DIR: explicit repository root.
- WAYANG_STATE_DIR: fallback root, with artifacts stored under agent-artifacts.
- If neither is configured, fromEnvironment() returns null; the application must report missing configuration rather than silently use temporary storage.
- Maximum archive size: 64 MiB, aligned with the current verifier limit.

## Flow

```mermaid
sequenceDiagram
    participant U as Upload/API
    participant V as AgentPackageArtifactVerifier
    participant S as AgentPackageArtifactStore
    participant C as JDBC Artifact Catalog
    participant FS as Filesystem
    U->>V: archive bytes + detached signature
    V->>V: digest, Ed25519, publisher trust, manifest and resource checks
    V-->>U: VerifiedArtifact (opaque verification result)
    U->>S: put(VerifiedArtifact, archive bytes)
    S->>S: snapshot bytes and compare SHA-256
    S->>FS: immutable object + coordinate index
    FS-->>S: durable content-addressed reference
    S-->>U: package ID, version, SHA-256
    U->>C: register immutable coordinate
    U->>C: retain(owner type, owner ID, coordinate)
    Note over U,C: Installation, release, deployment and publication lifecycles must maintain their own references
    Note over U,S: Permission approval and deployment are separate operations
```

## JDBC catalog and retention index

The relational catalog is separate from the filesystem/object store:

- `wayang_agent_package_artifact` stores immutable package coordinates, their SHA-256 digest and registration time.
- `wayang_agent_package_reference` stores owner-based references for installed agents, releases, deployments, published catalog versions or other durable consumers.
- The composite primary key makes repeated retention by the same owner idempotent.
- The foreign key prevents a reference from being created for a coordinate that has not been registered.
- `JdbcAgentPackageArtifactCatalog` is implemented in `wayang-store-jdbc`; the domain contract lives in `wayang-agent`.

Reference identity is the tuple `(ownerType, ownerId, packageId, version)`. Callers must make `ownerId` a stable, fully scoped identifier (for example tenant/project/installation or tenant/release/revision); the catalog does not infer tenant boundaries from opaque owner IDs. `releaseOwner` removes only references for the exact owner type and owner ID.

### Grace-period candidate selection

The catalog exposes two read paths:

- `findUnreferenced(limit)`: immediate unreferenced inventory for inspection and diagnostics. It has no age filter and must not be treated as a deletion authorization.
- `findUnreferencedBefore(createdBefore, limit)`: returns only coordinates registered at or before a caller-supplied cutoff and with no current owner references. Callers implement a grace period by passing `Instant.now().minus(gracePeriod)`.

The age filter is based on the coordinate's original `created_ms`; re-registering an immutable coordinate does not reset its age. A live reference always excludes the coordinate regardless of age. The query is bounded and read-only.

Example policy:

```java
Instant cutoff = clock.instant().minus(configuredArtifactGracePeriod);
List<ArtifactReference> candidates = catalog.findUnreferencedBefore(cutoff, 500);
```

Candidate selection remains advisory. A concurrent owner can retain a coordinate immediately after the query. A future collector must introduce an atomic claim/final re-check protocol that serializes reference creation, deletion intent, coordinate removal and blob-store deletion. It must also account for multiple package coordinates that share one content digest: a blob is deletable only when no retained coordinate references that digest. Until that protocol and lifecycle integrations exist, Wayang must not delete catalog rows or artifact bytes.

## Deliberate limitations

- No HTTP upload/download endpoints, marketplace catalog, publisher self-service, search, ranking, or package listing API.
- No S3-compatible backend yet; the interface is the extension point for one.
- Installed-agent JDBC save, upgrade and uninstall now maintain root-package and exact dependency references in the same PostgreSQL transaction as the installation record. Release, deployment and publication lifecycles are not yet wired to maintain references automatically.
- No package deletion or garbage collection. Candidate queries do not lock rows, reserve digests or prevent concurrent retains.
- No raw/unverified staging area. Only verifier-produced artifacts can enter through the public put contract.
- The repository does not persist verification receipts or re-evaluate current publisher revocation on every read. Verification is performed before storage; operators must define a separate re-verification/revocation policy before deployment.
- Artifact bytes are not tenant-isolated at the storage layer. Authorization must be enforced by the future API/catalog layer; storage must not be exposed directly to clients.
- Filesystem atomic-move support is required. Use a durable mounted volume in container deployments; do not use ephemeral container storage for production packages.

## Release dependency boundary

The generated Maven release lock and the Agent Package installation lock are different contracts. A Maven module lock does not identify Agent Package archives. Before release-owned references can be retained, published definitions must declare explicit Agent Package dependencies and the release planner must resolve those declarations to exact package IDs, versions and SHA-256 digests. See [Agent Package Dependencies in Generated Releases](AGENT-PACKAGE-RELEASE-DEPENDENCIES.md) for the decision and implementation sequence. Do not retain every package installed in a project: unused installations are not release dependencies.

## Next increments

1. Wire installed-agent persistence and release/deployment/catalog publication lifecycles to retain and release references transactionally with their own state changes.
2. Define an atomic GC claim/final-check protocol that handles concurrent retains and shared digests before any deletion is enabled.
3. Add an S3-compatible object-store adapter without changing the domain contract.
4. Add authorized upload/download APIs and marketplace publication, discovery and moderation lifecycle.


## Installed-agent retention integration (M1.10.1)

The JDBC `InstalledAgentStore` now maintains artifact references in the same PostgreSQL transaction as the installed-agent record:

- Save/upgrade writes the installed-agent record, removes the previous owner reference set and retains the new root package plus every exact dependency coordinate in one transaction.
- Each locked coordinate must already exist in `wayang_agent_package_artifact` and its stored digest must match the lock. Missing coordinates or digest mismatches abort and roll back the entire installation update.
- Repeated saves are idempotent, including unchanged coordinates. References are deduplicated when a lock repeats the same package coordinate.
- The owner type is `installed-agent`. The owner ID is a SHA-256 digest of the canonical tenant, project and installation tuple, keeping the identity bounded while preventing cross-tenant/project collisions.
- Uninstall deletes the installation and releases only its owner references in one transaction. Shared package coordinates remain protected while any other installation, release or deployment still references them.
- The in-memory store remains a lightweight implementation and does not participate in the JDBC artifact ledger.

This integration does not install artifact bytes or implicitly trust package coordinates. The artifact must already have been verified and registered by the artifact repository workflow. It also does not yet wire release locks, catalog publication or deployment lifecycle references.


## Publication and garbage-collection coordination

The storage-first/catalog-second publication sequence has a race with digest garbage collection. The required catalog-first reservation protocol, fencing, lease recovery and test matrix are defined in [Agent Package Publication and Garbage-Collection Coordination](AGENT-PACKAGE-PUBLICATION-GC-COORDINATION.md). Automatic deletion must remain disabled until that protocol is implemented and validated.
