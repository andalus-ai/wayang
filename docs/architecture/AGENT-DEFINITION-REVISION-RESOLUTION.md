# Wayang immutable agent definition revisions

## Ownership

Wayang is the source of truth for definitions authored and published in Wayang Studio. Andalus Runtime must not create a second persistence repository for these definitions. The Wayang adapter resolves a published definition and maps it into the logical Andalus `AgentDefinition` value.

The immutable Wayang coordinate is:

`(hostNamespace, tenantId, DefinitionKind.AGENT, definitionId, publishedVersion)`

Draft revision counters are mutable optimistic-concurrency tokens and must never be used as recovery revisions.

## Implemented adapter slice

`AgentDefinitionRevisionResolver` in `wayang-adapter-andalus`:

- Captures a revision reference only from a published version (`version >= 1`).
- Resolves only `DefinitionStore.getVersion(tenant, AGENT, id, version)`; it never calls `getLatest`.
- Canonicalizes the stored JSON tree by recursively sorting object keys, preserving array order, normalizing decimal numbers, and escaping strings before computing SHA-256.
- Verifies the tenant, kind, definition ID, published version and content digest before mapping.
- Applies a separately versioned mapper compatibility number.
- Uses the existing `AgentSpecLoader` and `AgentSpecMapper`, then verifies the resulting AgentSpec and Andalus agent IDs.
- Fails closed for missing versions, digest mismatch, unsupported host/kind/mapper versions and invalid or incompatible definitions.

The adapter depends on `wayang-api-core` because that is where the host-owned `DefinitionStore` contract lives. Runtime remains independent of Wayang.

## Security and current limits

The revision reference is an identity claim, not an authorization grant. The caller must authenticate the principal, verify tenant access and apply current execution permission/revocation policy before invoking this resolver or starting an agent. The current `DefinitionStore` contract has no revision-revocation query; this adapter therefore does not claim to enforce revocation. Do not infer authorization from `tenantId` in a checkpoint.

This slice is not yet wired into Andalus checkpoint creation or `AgentExecutionService.resume`. The reference is not yet encoded into `AgentContinuationSnapshot`; that requires a versioned snapshot-schema migration in the Andalus repository. Provider/model configuration and tool implementation revisions are also not pinned by this adapter. Consequently this work does not enable durable agent continuation and must not be described as completing M1.3.

Definitions that reference Wayang skills are rejected by the existing `AgentSpecLoader.fromMap` unless a host skill-resolution function is provided. Recovery must not silently omit skills or substitute current skill content. A later slice must pin skill revisions or explicitly reject such definitions at publication/recovery.

## Tests added

The resolver tests cover:

- Revision A remains resolvable after revision B is published.
- A different tenant's same-ID definition cannot satisfy the captured digest.
- Missing versions fail closed.
- Digest mismatch fails closed.
- Unsupported mapper compatibility versions fail closed.
- Canonical digests do not depend on object-key insertion order.

These tests are committed but require CI execution. They do not prove authorization/revocation integration, snapshot persistence, provider/tool pinning, or ReAct continuation.


## Portable Andalus handoff update (2026-12-30)

The adapter now exposes `ResolvedAgentDefinition.runtimeRevision()`, converting the Wayang-owned `RevisionReference` into Andalus Runtime SPI's `AgentDefinitionRevision`. This value preserves the exact host namespace, tenant, AGENT kind, logical definition ID, published version, canonical digest and mapper compatibility version. The Wayang adapter declares `andalus-runtime-spi` directly rather than depending on Wayang-specific types in Andalus Runtime.

Andalus Runtime now has an additive `AgentExecutionService.create(..., caller, revision)` handoff and validates tenant + logical agent identity. At a pause safe point it persists the portable coordinate in lifecycle checkpoint metadata.

**Integration status remains partial:** the Wayang generic `AndalusAgentInvoker` still uses the generic workflow `ExecutionService` and does not yet pass this revision to the Runtime execution service. Andalus REST `RuntimeAgentClient` also still uses its legacy resolver result. The coordinate is not yet assembled into the schema-3 `AgentContinuationSnapshot`, and no resume path is enabled. Keep these gaps explicit; conversion availability is not equivalent to end-to-end recovery.
