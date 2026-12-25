# Agent Package publisher trust configuration

Agent Package publisher keys are operator-controlled configuration. A package archive and its manifest are untrusted input; neither can add, replace, or revoke a trusted publisher key.

## Trust-file format

The REST host trust-file loader accepts UTF-8 text with one key per non-comment line:

```text
publisherId|keyId|base64X509Ed25519PublicKey|packageIdPrefixes|notBefore|notAfter|revoked
```

- `publisherId` and `keyId` identify the signer used by the detached signature envelope.
- The public key is an Ed25519 SubjectPublicKeyInfo (X.509 DER) value encoded with standard Base64.
- `packageIdPrefixes` is a comma-separated allowlist of package namespaces, such as `acme:,internal:`. Prefixes must use the package namespace syntax enforced by `TrustedPublisherKey`.
- `notBefore` and `notAfter` are ISO-8601 instants. The interval is inclusive at `notBefore` and exclusive at `notAfter`.
- `revoked` is exactly `true` or `false`. A revoked key remains represented for audit clarity but is never valid for verification.
- Blank lines and lines beginning with `#` are ignored. Duplicate publisher/key coordinates, malformed fields, invalid keys, invalid time windows and empty files are rejected.

Example (replace the illustrative key with the real Base64-encoded public key):

```text
# Publisher keys maintained by the platform operator
acme:publisher|release-2026|BASE64_X509_ED25519_PUBLIC_KEY|acme:|2026-01-01T00:00:00Z|2027-01-01T00:00:00Z|false
```

The loader rejects non-regular files, follows no symbolic links when opening the file, requires valid UTF-8, and enforces a 1 MiB maximum. Keep the trust file on an operator-managed, read-only mount; do not store private signing keys in Wayang.

## Rotation and revocation

1. Add the new public key with a distinct `keyId` and a bounded validity interval.
2. Publish packages signed by the new key and verify them in a staging environment.
3. Retain the old key during the planned overlap period if older package signatures still need to be verified.
4. Set the old key's `revoked` field to `true` or remove the entry when the operator decides it must no longer be trusted.

Key validity and revocation are checked at verification time. A key's namespace allowlist is enforced against the package ID, not merely the publisher string.

## REST host configuration and publication runtime

Publisher trust is opt-in:

```properties
wayang.agent-packages.publisher-trust-file=/etc/wayang/agent-package-publishers.txt
wayang.agent-packages.artifact-directory=/var/lib/wayang/agent-artifacts
quarkus.datasource.db-kind=postgresql
quarkus.datasource.jdbc.url=jdbc:postgresql://db/wayang
```

The trust file is loaded once at startup. A blank path, missing file, malformed entry, invalid UTF-8, or other load failure aborts startup rather than silently weakening verification. Mount it read-only and restrict it to operator-controlled configuration.

When the trust file is absent, the publication runtime remains unavailable and does not create a trust store, scheduler, or artifact store. When trust is configured, startup requires both a JDBC datasource (for the authoritative artifact catalog) and an explicit artifact directory (for content-addressed archive bytes); missing prerequisites fail closed. The host applies the existing idempotent JDBC schema scripts when `wayang.jdbc.init-schema=true` (the default), or expects the operator's migration process to have applied them when it is false. The REST adapter composes the framework-neutral `AgentPackagePublicationService` with the JDBC catalog, filesystem store, and a host-owned heartbeat scheduler. The scheduler is shut down with the REST host. The existing `ReleaseConfig` optional injection behavior is unchanged.

The runtime tests cover opt-out startup, missing prerequisites and scheduler ownership without a database. `AgentPackagePublicationRuntimeJdbcTest` additionally exercises schema initialization and a complete signed-package publication through the REST-host composition, including JDBC coordinate lookup and filesystem read-back. It runs only when `WAYANG_TEST_JDBC_URL` points to a disposable PostgreSQL test database; otherwise it returns without executing. Do not point it at a production database. This is an application-level runtime capability only: there is no upload endpoint or publisher trust administration. Automatic artifact GC remains disabled pending separate crash-recovery and concurrency verification.
