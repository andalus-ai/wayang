# Deterministic Generator Planning

> Status: initial pure planner implementation for WPF-004C. It orders already-resolved providers and checks their concrete output plans. It is not the trusted generation host.

## Ownership and inputs

`wayang-generator-planner` depends on `wayang-generator-spi`; it is separate from the provider-facing SPI and from `wayang-publish`'s production release compiler. A new module is justified because the planner is a reusable host-side orchestration concern and must not introduce planner implementation dependencies into provider contracts.

The planner accepts:

- `ProviderDescriptor`: a verified `ProviderIdentity` and required provider IDs.
- `ProviderPlan`: the corresponding provider-specific plan returned through the SPI.

The caller must already have authenticated the package, validated the manifest, resolved dependency version ranges to exact versions, checked provider API/model/target compatibility and created each provider plan. The planner deliberately does not parse manifests, access repositories, download packages, resolve templates, or verify signatures.

## Deterministic ordering

Dependencies are directed from prerequisite to dependent. A stable Kahn topological sort emits prerequisites before dependents. Whenever multiple providers are ready, provider IDs are ordered lexically. The result therefore does not depend on registry discovery order or input collection iteration order.

The planner also validates explicit intermediate artifacts. A provider plan may declare named artifact outputs backed by one of its concrete planned file outputs, and exact artifact inputs that identify a producer provider ID, artifact ID and expected artifact kind. Artifact producers must be selected, declared as required provider dependencies, and expose the exact artifact ID and kind. Missing producers/artifacts, self-consumption, duplicate IDs, unbacked output paths and kind mismatches fail closed. Artifact edges participate in the same deterministic topological sort as manifest provider dependencies; combined cycles are rejected. Artifact IDs are plan-local references, not filesystem paths or permission grants.

The planner also requires one planning policy for every selected provider. Each policy is the typed planning-relevant subset of a manifest already validated by the trusted host; it is not itself a signature or provenance proof. Provider identity must match exactly, the planned target must appear in the manifest deployment-target allowlist, and every output declaration's artifact kind must be included in the manifest artifact-kind support set. Every concrete output must match exactly one manifest declaration, with artifact kind, ownership and reconciliation identical to that declaration. Missing, ambiguous or metadata-mismatched declarations fail closed.

The planner rejects:

- More than one selected version for a provider ID.
- Missing required providers.
- Dependency cycles (with a stable set of involved IDs).
- Missing, duplicate or unknown provider plans.
- A plan whose provider identity/version differs from the resolved descriptor.
- Concrete output path collisions across providers.
- Missing/duplicate verified policies, manifest identity mismatch, unsupported targets, undeclared outputs, ambiguous glob matches and output metadata mismatch.

Output paths are compared case-insensitively for collision detection so a generation plan cannot behave differently on case-sensitive and case-insensitive developer filesystems. There is no implicit last-writer-wins behavior and no implicit cross-provider merge, even when an SPI output advertises a merge reconciliation mode. Cross-provider shared-output coordination requires a separately specified explicit merge contract.

## Current limits

This increment is pure planning only. It does not yet:

- Model template-pack dependency edges or resolve template-pack versions; those remain a separate follow-up.
- Execute providers, create isolated staging, enforce byte/file/CPU/memory/time limits or hard cancellation.
- Verify output receipts, clean failed staging directories, run generated-source validators, reconcile with developer files, preview diffs or atomically apply changes.

Those are host responsibilities and must not be inferred from the existence of this planner. Manifest-backed output policy validation is now implemented. The next slice should resolve template-pack dependency edges and exact pinned template-pack versions before any provider execution is enabled.

## Tests

The unit tests cover deterministic ordering independent of input order, prerequisite-before-dependent ordering, provider and artifact dependency failures/cycles, duplicate selected versions and artifact IDs, identity mismatch, missing/unknown plans, case-insensitive output collisions, target allowlists, output path patterns, ambiguous declarations, output metadata mismatch and artifact-to-file binding. Maven verification is pending until CI or a Maven-capable environment runs the module and parent reactor.
