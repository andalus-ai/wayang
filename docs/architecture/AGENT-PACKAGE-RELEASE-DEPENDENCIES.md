# Agent Package Dependencies in Generated Releases

> Status: M1.10.2 implementation boundary. The declaration and resolution contract is implemented in the Agent Package module; release export wiring, lockfile serialization, durable release records and release-owned retention remain subsequent increments.

## Definition declaration

A published definition may declare an optional top-level `agentPackageDependencies` array. Each entry has exactly these fields:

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

- `alias` is the stable name used by the definition's invocation binding.
- `installationId` selects one project installation; a package name is never used as an ambiguous lookup.
- `packageId` and `versionRange` constrain the expected package identity.
- `interfaceId` identifies the invocation contract expected by the published definition.
- Unknown fields, missing values, duplicate aliases and malformed arrays are rejected.
- The field is outside `AgentSpec`; existing agent invocation documents remain source-compatible.

## Resolution contract

`AgentPackageReleaseDependencyResolver` accepts only explicit declarations and a tenant/project-scoped installed-agent snapshot. It:

1. Rejects installations from another tenant or project.
2. Resolves by exact installation ID and checks package identity and the declared SemVer range.
3. Requires a verification receipt and an operator-supplied current-trust policy. The policy is the integration point for current key/publisher revocation checks; a historical receipt alone is not treated as current authorization.
4. Checks the root and every transitive locked coordinate against `AgentPackageArtifactCatalog`, including exact SHA-256 equality.
5. Produces a deterministic, immutable release-lock value and canonical SHA-256 digest.

The resolver does not query a network, download or install packages, execute code, grant permissions, deploy agents or retain artifacts. Callers must authorize the tenant/project before invoking it.

## M1.10.3 release export integration

The release planner now supports an opt-in integration configured through
`ReleaseService.withAgentPackageDependencyResolution(installedAgentStore, artifactCatalog, trustPolicy)`.

- It scans only published definition documents already selected for the release.
- It qualifies dependency aliases by definition kind and ID, since aliases are local to each definition.
- It reads installations through the tenant/project-scoped `InstalledAgentStore.list(tenantId, projectId)`.
- It resolves exact installation locks and verifies all root/transitive coordinates against the immutable artifact catalog.
- It adds `agentPackageLock` to the workspace bundle and recomputes the bundle SHA-256/HMAC before passing the bundle to the publisher.
- The publisher emits `src/main/resources/wayang/agent-packages.lock.json` and records its digest in `wayang/release.json`.

When declarations are present but the release service has not been configured with the installed-agent store, artifact catalog and current-trust policy, release generation fails closed. Releases without declarations preserve their previous behavior.

The Maven `src/main/resources/wayang/artifact-lock.json` is still generated independently and is not modified by this feature.

The REST `ReleaseConfig` now creates JDBC-backed installed-agent and artifact-catalog adapters when an operator-provided CDI `AgentPackageTrustStore` bean is available. It checks the receipt's publisher/key identity, current validity/revocation, package namespace and public-key fingerprint before allowing a release. If no trust-store bean is present, declarations fail closed. Durable trust administration and trust-store persistence remain operator/platform responsibilities.

Durable release records and release-owned reference retention are not part of this increment.

## Deliberate boundaries

- Installed packages not explicitly declared are excluded.
- The existing `wayang-artifact-lock.json` Maven module lock is unchanged.
- Existing `AgentPackageLock` remains the installation-time exact dependency lock.
- The release-lock model currently preserves the root alias and flattened transitive coordinates from the installation lock. Parent-edge provenance and a portable JSON lockfile format are a separate follow-up.
- Wiring declarations into the generated workspace bundle and release planner, durable release records, transactional `release` owner references, release history and retirement are not implemented by this increment.
