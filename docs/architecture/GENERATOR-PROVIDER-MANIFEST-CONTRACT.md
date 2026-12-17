# GeneratorProvider Manifest Contract (proposed)

> Status: proposed WPF-004A2 contract. The schema and fixtures are design artifacts; no production loader, registry, signature verifier or execution host is implemented by this change.

## Identity and versioning

A manifest uses `apiVersion: wayang.io/generator/v1alpha1` and `kind: GeneratorProvider`. This deliberately differs from the runtime plugin v1 envelope (`apiVersion: "1.0"`, `kind: Plugin`). The generator manifest is Wayang-owned and does not depend on `wayang-core` or reuse `PluginManifest` / `PluginDescriptor`.

- `metadata.id` is a stable reverse-domain provider ID; `metadata.version` is the provider package's SemVer version.
- `spec.providerApi` is a compatibility range for the future host SPI, not the provider package version.
- `modelSupport.apiVersions` and `documentKinds` declare the exact model contract surface the provider claims to understand.
- `targetSupport` declares provider output support. These identifiers are not the existing `ReleaseOptions.Target` enum and must not be inferred from it.
- `category` is a discovery/classification hint, not an execution privilege.

## Dependencies and lock boundary

Provider dependencies and template-pack dependencies are declared as ranges in the manifest. Resolution must produce exact versions and content digests in the proposed source-project generation lock (`wayang.lock.yaml`). The planner currently evaluates exact SemVer, `*`, caret, tilde, comparator conjunctions and `||` alternatives; unsupported range syntax must fail closed until the resolver and planner share a broader tested grammar. Do not add provider/template binaries to the existing production component lock or release artifact lock. A template pack is a separate package with its own identity, version, digest and compatibility declaration.

The manifest does not authorize network downloads. Resolution is a separate trusted operation; package bytes must be obtained from configured repositories or local caches, then digest/signature verified before execution. A selected template pack is represented to the planner by its exact ID/version/digest and its resolved dependency requirements. The planner checks dependency closure, version-range compatibility and deterministic order, but it does not verify package bytes or signatures. Optional missing template-pack dependencies may be omitted; if an optional pack is selected, it must satisfy the declared range.

## Configuration and outputs

The configuration schema is a package-relative JSON file. The host must reject absolute paths, traversal, symlink escape and digest mismatch; it must not fetch a remote schema URI. Provider-specific configuration is validated against that schema before planning. Credentials and secret values are forbidden; configuration may contain opaque secret references only where the host contract explicitly supports them.

Each output declaration is an allowlist of relative path patterns, artifact kind, ownership and reconciliation strategy. The host's portable glob syntax is deliberately small: `*` matches zero or more characters within one path segment; `?` matches one character within one segment; `**` matches across path segments; and `{a,b}` matches one of the comma-separated alternatives. A `**/` prefix may match zero or more directory segments. Braces cannot nest and alternatives cannot be empty. Matching is case-sensitive, while collision detection is case-insensitive for portability.

The concrete planned path must match exactly one declaration and its artifact kind, ownership and reconciliation values must match that declaration exactly. No match or multiple matches is rejected. `generated` outputs are provider-owned but still subject to prior-baseline comparison; `shared` outputs require a supported merge strategy. Unknown files remain developer-owned. A declared pattern is not permission to delete a directory or overwrite untracked files.

## Trust and execution

The manifest is an untrusted claim, not a grant. The future host separately verifies publisher identity, package digest and signature against trust policy. Requested capabilities are intersected with host policy; the host may deny any request. Filesystem access is staging-only, network is denied by default, and secrets are reference-only. Resource limits are mandatory upper bounds, not guaranteed allocations. Providers execute only in an appropriately isolated host; an in-process classloader is not a security boundary.

The schema intentionally has no command, executable, arbitrary URL, secret-value, or inline script field. Signatures and package attestations are verified from the package/repository envelope, not trusted from a self-asserted manifest field.

## Fixtures

- `fixtures/quarkus-provider.valid.json`: backend provider with a pinned template dependency to be resolved by the project lock.
- `fixtures/flutter-provider.valid.json`: frontend provider and provider dependency; demonstrates multiple frontend deployment targets without coupling to release targets.
- `fixtures/invalid-runtime-plugin-shape.invalid.json`: runtime plugin envelope is not accepted as a generator manifest.
- `fixtures/invalid-unrestricted-permissions.invalid.json`: traversal output, unrestricted filesystem/network/secrets and unbounded resources are intentionally invalid.

Validate fixtures with a JSON Schema 2020-12 validator. The two valid fixtures are schema examples, not proof that the referenced providers or template packs exist or are executable.

## Compatibility and evolution

The host must evaluate provider API compatibility, model API versions, document kinds, target/artifact kinds, dependency ranges and configuration schema before planning. A provider may report unsupported constructs at planning time even when its manifest's broad document-kind declaration matches. Unknown top-level/spec fields fail closed in v1alpha1; extension data must be namespaced under `extensions` and must not change core semantics. Breaking changes require a new manifest API version or an explicitly documented compatible evolution.
