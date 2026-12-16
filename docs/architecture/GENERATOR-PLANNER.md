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

The planner rejects:

- More than one selected version for a provider ID.
- Missing required providers.
- Dependency cycles (with a stable set of involved IDs).
- Missing, duplicate or unknown provider plans.
- A plan whose provider identity/version differs from the resolved descriptor.
- Concrete output path collisions across providers.

Output paths are compared case-insensitively for collision detection so a generation plan cannot behave differently on case-sensitive and case-insensitive developer filesystems. There is no implicit last-writer-wins behavior and no implicit cross-provider merge, even when an SPI output advertises a merge reconciliation mode. Cross-provider shared-output coordination requires a separately specified explicit merge contract.

## Current limits

This increment is pure planning only. It does not yet:

- Validate concrete planned outputs against the verified manifest's path-pattern, artifact-kind, ownership and reconciliation allowlists.
- Model declared intermediate artifact inputs/outputs or template-pack dependency edges.
- Validate one common deployment target across all provider plans.
- Execute providers, create isolated staging, enforce byte/file/CPU/memory/time limits or hard cancellation.
- Verify output receipts, clean failed staging directories, run generated-source validators, reconcile with developer files, preview diffs or atomically apply changes.

Those are host responsibilities and must not be inferred from the existence of this planner. The next slice should add manifest-backed plan validation and explicit input/output artifact edges before any provider execution is enabled.

## Tests

The unit tests cover deterministic ordering independent of input order, prerequisite-before-dependent ordering, missing dependencies, cycles, duplicate selected versions, identity mismatch, missing/unknown plans and case-insensitive output collisions. Maven verification is pending until CI or a Maven-capable environment runs the module and parent reactor.
