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

## Revision-aware invocation

`RevisionAwareAndalusAgentInvoker` is an additive invocation path alongside the existing `AndalusAgentInvoker`:

- It resolves a `ResolvedAgentDefinition` from a host-supplied `PublishedAgentDefinitionProvider`. The provider must use the exact revision selected by the workflow/deployment binding; it must not silently resolve latest.
- It obtains `AgentCallerContext` from a host-supplied `AgentCallerContextProvider` backed by the authenticated request boundary. Caller identity is never read from workflow input.
- It verifies tenant and logical agent ID consistency before calling Runtime.
- It calls `AgentExecutionService.create(definition, request, budget, caller, revision)`, passing the portable `AgentDefinitionRevision` as a typed argument rather than encoding it in arbitrary input parameters.
- It maps Wayang's step and timeout limits to the Runtime `ExecutionBudget`, and carries the rendered prompt and workflow inputs in the typed `AgentRequest`.
- The existing generic `AndalusAgentInvoker` and generic workflow `ExecutionService` path remain unchanged for compatibility.

The adapter adds a direct `andalus-runtime-core` dependency because it invokes the Runtime lifecycle service. Deployments must provide a compatible Andalus version containing the additive revision-aware creation overload.

## Security and current limits

The revision reference is an identity claim, not an authorization grant. The caller must authenticate the principal, verify tenant access and apply current execution permission/revocation policy before invoking this adapter. The current `DefinitionStore` contract has no revision-revocation query; this adapter therefore does not claim to enforce revocation. Do not infer authorization from `tenantId` in a checkpoint.

The `PublishedAgentDefinitionProvider` is an explicit host integration seam, not a registry or a fallback policy. Production wiring must resolve the exact immutable `RevisionReference` from trusted workflow/deployment state and then call `AgentDefinitionRevisionResolver.resolve(reference)`. Do not derive revision coordinates from untrusted invocation input or call `getLatest` for recovery.

This invocation slice passes the host revision into Andalus execution creation and lifecycle checkpoint metadata. It does not yet assemble the revision into `AgentContinuationSnapshot`, implement exact-revision resume, or enable continuation. Provider/model configuration and tool implementation revisions are also not pinned by this adapter. Consequently this work does not enable durable agent continuation and must not be described as completing M1.3.

Definitions that reference Wayang skills are rejected by the existing `AgentSpecLoader.fromMap` unless a host skill-resolution function is provided. Recovery must not silently omit skills or substitute current skill content. A later slice must pin skill revisions or explicitly reject such definitions at publication/recovery.

## Tests added

Resolver tests cover:

- Revision A remains resolvable after revision B is published.
- A different tenant's same-ID definition cannot satisfy the captured digest.
- Missing versions fail closed.
- Digest mismatch fails closed.
- Unsupported mapper compatibility versions fail closed.
- Canonical digests do not depend on object-key insertion order.

Revision-aware invoker tests cover:

- Exact published revision and authenticated caller are passed to Runtime creation.
- Tenant mismatch is rejected before Runtime execution creation.
- Step and timeout limits are transferred into the Runtime budget.
- The final response content is mapped to Wayang's `output` convention.

These tests are committed but require CI execution. They do not prove authorization/revocation integration, snapshot persistence, provider/tool pinning, or ReAct continuation.
