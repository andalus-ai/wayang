# Deterministic Generator Planning

> Status: initial pure planner implementation for WPF-004C. It orders already-resolved providers and checks their concrete output plans. It is not the trusted generation host.

## Ownership and inputs

`wayang-generator-planner` depends on `wayang-generator-spi`; it is separate from the provider-facing SPI and from `wayang-publish`'s production release compiler. A new module is justified because the planner is a reusable host-side orchestration concern and must not introduce planner implementation dependencies into provider contracts.

The planner accepts:

- `ProviderDescriptor`: a verified `ProviderIdentity`, required provider IDs and manifest-declared template-pack requirements.
- `ProviderPlan`: the corresponding provider-specific plan returned through the SPI.

The caller must already have authenticated packages, validated manifests, resolved provider and template-pack ranges to exact versions, checked provider API/model/target compatibility, verified package bytes against their digests, and created each provider plan. The planner deliberately does not parse manifests, access repositories, download packages, or verify signatures.

## Deterministic ordering

Dependencies are directed from prerequisite to dependent. A stable Kahn topological sort emits prerequisites before dependents. Whenever multiple providers are ready, provider IDs are ordered lexically. The result therefore does not depend on registry discovery order or input collection iteration order.

The planner also validates explicit intermediate artifacts. A provider plan may declare named artifact outputs backed by one of its concrete planned file outputs, and exact artifact inputs that identify a producer provider ID, artifact ID and expected artifact kind. Artifact producers must be selected, declared as required provider dependencies, and expose the exact artifact ID and kind. Missing producers/artifacts, self-consumption, duplicate IDs, unbacked output paths and kind mismatches fail closed. Artifact edges participate in the same deterministic topological sort as manifest provider dependencies; combined cycles are rejected. Artifact IDs are plan-local references, not filesystem paths or permission grants.

The planner also resolves the selected template-pack closure. `ResolvedTemplatePack` carries an exact SemVer version, a canonical `sha256:` content digest and its own template-pack dependency requirements. Every required pack must be present, each selected version must satisfy the consumer's declared range, and transitive pack dependencies receive the same checks. Optional missing dependencies are omitted; optional dependencies that are present must still satisfy their range. Unreferenced resolved packs are rejected. Exact pins and digests are retained in `GenerationPlan`; the planner validates digest syntax but the trusted resolver must verify the actual package bytes and provenance.\n\nThe planner accepts exact SemVer, `*`, caret (`^`), tilde (`~`), comparator conjunctions (for example `>=1.2.0 <2.0.0`) and `||` alternatives. Unsupported range syntax fails closed; this is the planner's supported subset, not a claim that every syntax accepted by the manifest schema is implemented.\n\nProvider dependencies, artifact dependencies, template-pack dependencies and provider-to-template-pack requirements are combined into one deterministic DAG. Template packs are ordered before every provider that requires them; transitive packs are ordered before dependent packs. The result exposes both `dependencyOrder` (typed provider/template-pack nodes) and filtered provider/template-pack order views.\n\nThe planner also requires one planning policy for every selected provider. Each policy is the typed planning-relevant subset of a manifest already validated by the trusted host; it is not itself a signature or provenance proof. Provider identity must match exactly, the planned target must appear in the manifest deployment-target allowlist, and every output declaration's artifact kind must be included in the manifest artifact-kind support set. Every concrete output must match exactly one manifest declaration, with artifact kind, ownership and reconciliation identical to that declaration. Missing, ambiguous or metadata-mismatched declarations fail closed.

The planner rejects:

- More than one selected version for a provider ID.
- Missing required providers.
- Provider, artifact and template-pack dependency cycles (with a stable set of involved node IDs).\n- Missing or incompatible template-pack versions, missing transitive dependencies, duplicate pack IDs and unreferenced selected packs.
- Missing, duplicate or unknown provider plans.
- A plan whose provider identity/version differs from the resolved descriptor.
- Concrete output path collisions across providers.
- Missing/duplicate verified policies, manifest identity mismatch, unsupported targets, undeclared outputs, ambiguous glob matches and output metadata mismatch.

Output paths are compared case-insensitively for collision detection so a generation plan cannot behave differently on case-sensitive and case-insensitive developer filesystems. There is no implicit last-writer-wins behavior and no implicit cross-provider merge, even when an SPI output advertises a merge reconciliation mode. Cross-provider shared-output coordination requires a separately specified explicit merge contract.

## Current limits

This increment is pure planning only. It does not yet:

- Verify template-pack package signatures/digests or compatibility claims; those remain trusted-resolver responsibilities.
- Execute providers, create isolated staging, enforce byte/file/CPU/memory/time limits or hard cancellation.
- Verify output receipts, clean failed staging directories, run generated-source validators, reconcile with developer files, preview diffs or atomically apply changes.

Those are host responsibilities and must not be inferred from the existence of this planner. Manifest-backed output policy validation, explicit artifact edges and template-pack dependency ordering are now implemented in the pure planner. The next slice must define and verify the portable source-project generation lock before any provider execution is enabled.

## Tests

The unit tests cover deterministic ordering independent of input order, prerequisite-before-dependent ordering, provider, artifact and template-pack dependency failures/cycles, SemVer range compatibility, exact digest pins, duplicate selected versions and artifact IDs, identity mismatch, missing/unknown plans, case-insensitive output collisions, target allowlists, output path patterns, ambiguous declarations, output metadata mismatch and artifact-to-file binding. Maven verification is pending until CI or a Maven-capable environment runs the module and parent reactor. The source-lock schema fixtures include a valid canonical-digest example and an invalid secret-bearing field example; schema-validator execution remains pending.


## Portable source-generation lock (WPF-004C increment)

The source-project generation lock is a Wayang-owned portable contract, distinct from `ComponentLockfile`, `ReleaseArtifactLockfile`, and the production release bundle. The file name is `wayang.lock.yaml`; the normative data shape is described by [the v1alpha1 JSON Schema](../schemas/source-generation-lock/v1alpha1/schema.json), which validates the YAML data model after parsing.

The lock pins the project identity, canonical model API and snapshot digest, selected generation targets, exact provider and template-pack versions and package SHA-256 digests, provider API compatibility declarations, publisher/provenance references, logical repository IDs, provider configuration digests, and typed dependency order. It deliberately contains no repository URL, credential, secret value, machine path or provider configuration payload. Provider and template-pack dependencies must appear before their dependents.

The Java `SourceGenerationLock` model is immutable, validates graph closure/order and recomputes a canonical SHA-256 digest. Canonicalization sorts targets, provider and template-pack entries, and dependency lists while preserving the resolved dependency order. The digest detects lock-content modification; it does not authenticate package bytes, publisher signatures or provenance.

`SourceGenerationLockCodec` reads and writes the portable `wayang.lock.yaml` format using SnakeYAML's `SafeConstructor`. It enforces a 1 Mi-character input ceiling, a bounded nesting depth, zero collection aliases, duplicate-key rejection, string-only map keys, known-field allowlists, primitive type checks and model/digest validation. The writer emits block-style YAML with stable field order and sorted package entries. JSON Schema 2020-12 and canonical JSON/YAML fixtures describe the same v1alpha1 shape. The codec does not itself run the JSON Schema validator; its strict model construction provides runtime structural validation.

The trusted resolver must independently fetch from configured sources and verify package bytes, publisher identity, signatures and provenance before a provider can be considered executable. The codec does not resolve repositories, load secrets or execute providers. Lock update UX, trusted resolver integration and execution-host enforcement remain unimplemented. Do not enable provider execution on the basis of a valid lock alone.


## Trusted package verification boundary (WPF-004D)

The planner module now contains a small, transport-neutral verification boundary:

- PackageVerificationService.coordinates(lock) derives exact provider/template-pack coordinates in the lock's validated dependency order.
- PackageArtifactResolver resolves only the requested coordinate through host-configured logical repository IDs. A lock never supplies a URL or credential.
- PackageVerificationService checks resolver-returned coordinate and repository identity, streams bytes through SHA-256 under a configured maximum byte count, and compares the actual digest to the lock.
- PackageProvenanceVerifier is a separate injected trust-policy boundary. It receives the exact coordinate, verified digest and byte count; its result must echo that exact subject digest and size, affirm the locked publisher and opaque attestation reference, and identify the verifier and trust policy.
- VerificationReceipt is immutable evidence of that verification pass.

The service fails closed on absent artifacts/streams, coordinate or repository mismatch, digest mismatch, size overflow, provenance rejection or identity mismatch. Artifact and stream resources are closed on success and failure.

**Security limitation:** this is a verification orchestration contract, not a configured production trust system. No concrete repository adapter, cryptographic signature/attestation verifier, operator trust-root loader, revocation policy, persistent content-addressed cache or end-to-end package pipeline is supplied by this increment. A receipt is not a durable execution authorization and does not retain package bytes. A future execution host must consume immutable verified bytes or re-resolve and reverify them before loading code.

No provider is loaded or executed. There is no filesystem staging, process isolation, network permission, secret resolution, cancellation enforcement or atomic reconciliation in this increment. Unit tests are authored; Maven verification remains pending.
