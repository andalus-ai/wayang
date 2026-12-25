# Safe offline installation

`ReleaseOfflinePackageInstaller.install(packageFile, trustedReleaseSigner, destination)` verifies and installs a package into a new directory.

## Input snapshot and trust boundary

- The installer requires a regular, non-symbolic-link source file and opens it with `NOFOLLOW_LINKS`.
- It copies the opened source stream once into a unique temporary directory beside the destination. The compressed input is bounded to 2 GiB plus 128 MiB of ZIP/metadata overhead.
- The copied bytes become the artifact of record. The installer does not claim that the caller's source was immutable while it was copied; a concurrent source write can affect the copied bytes. The staged copy must independently pass the complete signed-package verifier.
- Verification and extraction both use the exact same staged package path. The caller-controlled source path is never reopened after staging.
- Temporary package staging is cleaned on success and failure. The directory is created by the service process and must remain inaccessible to untrusted OS principals; same-identity processes are outside this filesystem isolation boundary.
- The lower-level `ReleaseOfflinePackageVerifier.verify(Path, PublicKey)` remains an in-place verifier. Calling it directly does not create a stable snapshot or make its returned path safe for later consumption.

## Installation guarantees

- Requires an existing, non-symlink destination parent and a destination that does not already exist.
- Creates a unique extraction staging directory beside the destination, ensuring staging and publication use the same filesystem.
- Revalidates archive entry paths, rejects directory entries and duplicate targets, and creates output files with create-new/no-follow-link semantics.
- Enforces entry-count, per-entry, and total uncompressed size limits while streaming.
- Re-hashes every extracted POM/JAR and compares it with the verified signed artifact inventory.
- Publishes the completed directory with an atomic move. If the filesystem cannot provide atomic publication, installation fails rather than exposing a partial tree.
- Removes extraction staging after any failed installation.

The installer never executes scripts, plugin code, Maven, or application binaries. It lays out the verified package, including the `release/` metadata and `repository/` Maven repository tree. Application activation, service registration, migration, health checks, and rollback are intentionally separate lifecycle operations.

## Result semantics

A returned `InstallationResult` means the verified directory was atomically published. It does not mean that the application was started or became healthy. The package's existing signed verification receipt remains an attestation of verification; a deployment controller should record activation and health outcomes in its own append-only lifecycle log.
