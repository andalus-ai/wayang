# Agent Package S3-Compatible Artifact Store

## Scope

The optional wayang-agent-store-s3 module implements the existing AgentPackageArtifactStore contract. It depends on wayang-agent; core package models and the filesystem implementation do not depend on AWS SDK classes. Community/local installations can continue using filesystem storage without adding an S3 client.

## Object layout

- Archive bytes: objects/sha256/<first-two-hex>/<full-sha256>.
- Coordinate index: coordinates/<sha256(package-id + newline + version)>.ref.
- An optional prefix scopes a deployment or tenant namespace.

Coordinate records contain only the lowercase SHA-256 digest. Caller-provided package IDs and versions never become object-key path segments.

## Write protocol

1. Accept only a verifier-produced VerifiedArtifact.
2. Recompute and compare archive SHA-256; reject empty archives and archives larger than 64 MiB.
3. Store the immutable content-addressed object.
4. Create the package/version coordinate with conditional If-None-Match: *.
5. If another writer wins, read the existing coordinate and accept only an identical digest.

A failed coordinate write can leave an unreferenced content object. This is safe and may be reclaimed later by a collector that coordinates with AgentPackageArtifactCatalog; this adapter does not delete objects.

## Read protocol

Archive reads are bounded by the same 64 MiB contract as the filesystem store and always recompute SHA-256 before returning bytes. Missing objects/coordinates return Optional.empty(); corrupt content raises an integrity exception.

## Credentials and endpoints

Construct S3Client outside the adapter. Use the AWS SDK default credential provider chain, workload identity, IAM roles, or another external provider. For MinIO and other compatible services, configure endpoint override, region, and path-style access in the hosting runtime. Do not put access keys, secret keys, session tokens, or endpoint credentials in package manifests or committed application properties.

## Boundaries

- Filesystem storage remains the default for local and offline Community use.
- S3 is opt-in and does not introduce AWS dependencies into wayang-agent.
- The JDBC AgentPackageArtifactCatalog remains the source for owner retention references.
- This increment does not implement bucket provisioning, IAM policy creation, KMS key management, lifecycle policies, garbage collection, multi-region replication, or marketplace APIs.
- The 64 MiB archive limit is below S3's single-PUT limit, so this implementation uses one PutObject rather than multipart upload.


## Adapter contract tests

The S3 module includes a protocol-level test fixture backed by the JDK HTTP server.
It drives the real AWS SDK S3 client through endpoint override and path-style
addressing, without Docker or an external MinIO dependency. The tests cover
HEAD/GET/PUT object operations, coordinate lookup, verified archive uploads,
idempotent publication, immutable package versions, missing keys, malformed
coordinate records, and digest mismatch detection. A production MinIO compatibility test
can be added to the deployment integration suite when that infrastructure is
available.
