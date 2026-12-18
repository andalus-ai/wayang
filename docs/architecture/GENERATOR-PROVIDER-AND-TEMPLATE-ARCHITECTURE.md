# Generator Provider and Template Architecture

> Status: proposed WPF-004 architecture. The initial Java contract module `wayang-generator-spi` and pure deterministic planner are implemented; the portable source-generation lock model/schema and strict YAML codec are implemented in `wayang-generator-planner`. Trusted resolver integration, staging host, Quarkus/Flutter generators, marketplace and multi-target generation are not implemented or verified.

## 1. Governing principle

The canonical Wayang application model is the stable input to generation. Generator providers are replaceable implementations that translate supported model capabilities into ordinary, editable application source. Template packs provide independently versioned patterns, fragments, defaults and static assets.

Wayang owns model validation, generation planning, dependency/provenance integration and safe reconciliation. Providers own technology-specific translation. Generated applications must build and run without Studio, Console, a provider registry or marketplace access.

Keep the following artifacts and concerns distinct:
- Portable source-project descriptor and canonical application/domain documents.
- Workspace import/export bundle (wayang.workspace).
- Immutable production release manifest and archive.
- Runtime feature selection (WAYANG_PROFILE).
- Studio mode, capability pack, product entitlement, generator selection and deployment topology.

This architecture extends the existing project/publish system. It does not introduce a competing compiler or lockfile.

## 2. Terms and boundaries

| Concept | Responsibility | Not equivalent to |
|---|---|---|
| Generator provider | Implements model-to-output translation for a declared technology/artifact family | Studio mode, plugin runtime, deployment target |
| Template pack | Versioned content consumed by one or more compatible providers | Provider executable logic or application model |
| Generator bundle | Compatible, pinned provider/template set for a generation request | WAYANG_PROFILE or deployment topology |
| Generation plan | Deterministic graph of providers, inputs, outputs, ownership and validation | Runtime workflow plan |
| Generation manifest | Per-file ownership and provenance record | Release manifest or dependency lock |
| Generated application | Ordinary source/build/deployment files | Studio-dependent runtime |

Provider packages and template packs have separate identities, versions and digests. A provider may consume multiple packs; a pack may be shared by compatible providers.

## 3. Provider families

The registry should support extensible families without requiring every project to use every family:

- Backend/application: Quarkus is the first candidate; other frameworks can be independent providers.
- Frontend: Flutter first; web/React and other targets later.
- API/event contracts: OpenAPI, event schemas, client/server stubs and typed bindings.
- Data/persistence: schema and migration artifacts, repositories and storage adapters.
- Infrastructure/deployment: containers, Compose, Kubernetes, Helm, Terraform and target packaging.
- CI/CD and quality: build/test pipelines, static analysis and supply-chain evidence.
- Cross-cutting operations: observability, security and policy artifacts derived from explicit model contracts.

Backend and frontend are independent first-class targets. Backend-only applications are valid; multiple frontends may bind to shared application contracts.

## 4. Provider manifest and SPI

A provider manifest must declare:
- Stable provider ID, semantic version and provider API compatibility.
- Supported model API versions and domain document kinds.
- Category, capabilities and deployment-target compatibility.
- Typed configuration schema and required inputs.
- Output path patterns, ownership defaults and collision policy.
- Provider/template dependencies, exact lock resolution and digests.
- Publisher identity, signature metadata, permissions and resource limits.

Illustrative manifest (not a currently supported schema):

~~~yaml
apiVersion: wayang.io/generator/v1alpha1
kind: GeneratorProvider
metadata:
  id: wayang.quarkus
  version: 1.0.0
spec:
  category: backend
  providerApi: ">=1.0.0 <2.0.0"
  modelApi: [wayang.io/v1alpha1]
  documentKinds: [Application, AgentDefinition, BPMNProcess, DMNDecision, IntegrationFlow]
  targets: [standalone, service]
  capabilities: [backend.application, component.binding, secret.reference]
  outputs:
    - path: backend/**
      ownership: generated
  permissions:
    filesystem: staging-only
    network: none
~~~

The Java 21 contract module is specified in [Generator Provider Java SPI](GENERATOR-PROVIDER-JAVA-SPI.md). It remains small and transport-neutral at its data-contract boundary; its `InputStream` and Java interface methods are local-process APIs, not a remote wire protocol. Pseudocode:

~~~text
describe() -> ProviderDescriptor
supports(modelSnapshot, target) -> SupportReport
plan(context) -> ProviderPlan
generate(plan, stagingWorkspace) -> GeneratedOutputReport
validate(plan, generatedOutputs) -> ValidationReport
~~~

Optional migration hooks require an explicit compatibility contract. Providers must not mutate the source project, write directly to the developer's working tree, publish releases, resolve secrets or silently change deployment topology. A manifest is a claim to validate, not proof of behavior.

### 4.1 Manifest contract

The proposed v1alpha1 envelope, JSON Schema 2020-12 definition, compatibility rules and conformance fixtures are specified in [GeneratorProvider Manifest Contract](GENERATOR-PROVIDER-MANIFEST-CONTRACT.md). This contract is deliberately Wayang-specific and separate from the runtime Plugin v1 manifest. It is a declarative claim only; production loading, signature verification and execution enforcement remain future implementation work.

## 5. Deterministic multi-provider planning

Generation stages:

1. Snapshot and validate immutable application/domain documents.
2. Resolve provider and template versions through the proposed source-project generation lock (WPF project contract); resolve runtime component and artifact dependencies through the existing production release locks.
3. Build a deterministic provider dependency DAG and enumerate inputs, outputs, ownership and target constraints.
4. Generate into an isolated staging workspace in dependency order.
5. Validate declared outputs, schemas, cross-provider contracts, path safety and configured build/test checks.
6. Reconcile against the prior baseline and current tree using WPF-003 ownership rules.
7. Preview file-level changes/conflicts/deletions and apply atomically only after explicit approval.
8. Record provider/template versions, digests, model references, output hashes and reconciliation results in the generation manifest.

Reject cycles, missing dependencies, ambiguous providers and output conflicts before generation. Ordering must not depend on registry discovery order. Providers communicate through declared plan artifacts and typed contracts, never undocumented intermediate files. Last-writer-wins is prohibited; conflicts require disjoint ownership or an explicit structured merge/extension strategy.

### 5.1 Initial planner implementation\n\nThe `wayang-generator-planner` module depends only on `wayang-generator-spi`. It accepts provider plans, descriptors and typed planning policies derived from manifests that the trusted host has already validated. It computes a stable topological order across provider, artifact and template-pack dependencies; checks exact provider identity, target support, one-and-only-one manifest output declaration match, artifact-kind/ownership/reconciliation agreement, artifact producer bindings, resolved template-pack SemVer ranges and dependency closure; and rejects cycles, missing/duplicate nodes, unreferenced packs and cross-provider output collisions. Output collision detection is case-insensitive to avoid platform-dependent results. The planner performs no I/O, package resolution, signature verification, provider execution, staging or reconciliation. A separate portable source-generation lock model now records exact provider/template package pins, model snapshot digest, publisher/provenance references and dependency order; it computes a canonical lock digest but does not authenticate package bytes. See [Deterministic Generator Planning](GENERATOR-PLANNER.md).\n\n## 6. Project configuration and compatibility

Provider selection belongs in the source project's generation configuration, separate from deployment target configuration:

~~~yaml
apiVersion: wayang.io/v1alpha1
kind: Generation
spec:
  providers:
    - id: wayang.contracts
      version: 1.0.0
    - id: wayang.quarkus
      version: 1.0.0
      config:
        javaPackage: com.example.orders
    - id: wayang.flutter
      version: 1.0.0
    - id: wayang.docker
      version: 1.0.0
~~~

This is illustrative; the schema and IDs must be agreed before implementation. Pin exact resolved versions and digests in the proposed WPF source-project lock when that contract is implemented; do not overload the production component or artifact locks.

Compatibility is multidimensional: provider API, model API, domain document versions, provider version, template version, output contract and target capabilities, plus runtime/component/artifact requirements. The same model snapshot, lock, configuration and deterministic inputs should yield identical declared outputs. Exclude timestamps, random identifiers, host paths and secrets from generated content and digests.

Provider/template upgrades are explicit: resolve candidates, check compatibility, generate in staging, show diffs and migration notes, then reconcile. Never auto-upgrade during project open or ordinary release generation. Missing historical providers may limit regeneration in Studio, but must not prevent a developer from building already-generated source.

## 7. Source ownership and generated application independence

Every output follows WPF-003 ownership:
- generated: provider-owned, reproducible, updated only after baseline comparison;
- custom: developer-owned and never overwritten;
- shared: explicit merge/reconciliation strategy;
- external: referenced but not mutated.

Unknown files default to developer-owned. Output declarations are allowlists, not permission to overwrite an entire directory. The generation manifest records provider/template identity and version, model references, generated digest, baseline and ownership per file.

Generated output is ordinary source and build configuration. It must remain buildable, testable and deployable with normal toolchains. Studio rediscovery is optional and compatibility-aware; opening is read-only, and synchronization requires explicit preview and approval.

## 8. Security and trust

- Treat provider packages, manifests, templates and generated output as untrusted.
- Verify publisher trust, signatures, content digests, compatibility, dependencies and policy before execution.
- Use an isolated host appropriate to the implementation (restricted process/container, for example). Do not treat an in-process classloader as a security boundary or promise arbitrary hot loading.
- Restrict writes to a fresh staging directory and declared paths; reject traversal, symlink escape, undeclared writes and oversized output.
- Deny network access by default; grant only explicit auditable capabilities.
- Pass secret references only when required; never resolve or write secret values during source generation.
- Bound CPU, memory, wall-clock time, output count/size and diagnostics. Redact logs.
- Produce SBOM/provenance for provider/template artifacts and generated dependencies where supported.

## 9. Marketplace and repository ownership

A marketplace is a catalog/distribution surface, not the execution engine. Separate provider implementation, template package, signed artifact repository, catalog, trust/approval policy and generation host. Community/local use must work offline with trusted local providers. Marketplace availability is never a generated application's runtime dependency.

Wayang owns provider catalog, planner, validation, provenance integration and reconciliation orchestration. Extend existing wayang-publish, extension registry and component/artifact lock pipeline; do not duplicate them. Check andalus-ai/wayang-core before introducing a shared SPI/manifest; only stable contracts with real cross-product consumers belong there, and no unpublished Core artifact may be added as a dependency. Provider implementations may live in independent packages/repos. Studio configures and previews generation; Console may later manage provider inventory/distribution but does not own code generation.

## 10. Testing and conformance

Each provider needs manifest fixtures; supported/unsupported model fixtures; deterministic golden outputs; path/ownership tests; model/API compatibility tests; dependency/conflict tests; generated-project build smoke tests; upgrade/reconciliation tests; and security tests for traversal, symlink escape, undeclared writes, resource limits and secret leakage.

Planner tests must cover deterministic DAG ordering, cycles, duplicate IDs, output collisions, missing providers, incompatible targets, partial failure cleanup and atomic apply. Generated-source compilation is distinct from deployment against real external engines/services.

## 11. JHipster-inspired, not JHipster-copied

Adopt useful patterns—application recipes, sub-generators, reusable templates, explicit options, upgrade diffs and extensible blueprints—without copying framework-specific assumptions. Wayang is multi-domain and multi-target: the canonical model and typed contracts remain authoritative; provider composition replaces a single framework-specific generator.

## 12. Implementation sequence

| Increment | Scope | Exit evidence |
|---|---|---|
| WPF-004A1 | Audit existing publish, extension, Core and lock seams | Audit document grounded in current source; no duplicate registry/compiler/lock |
| WPF-004A2 | Define provider manifest/schema and fixtures | Wayang-specific schema, compatibility rules and valid/invalid fixtures (design contract and fixtures authored; no loader implemented) |
| WPF-004B | Provider SPI and conformance contract | Merged Java SPI module and unit tests; Maven verification and host-level manifest/allowlist conformance remain pending |\n| WPF-004C (initial slice) | Deterministic dependency and output planner | Pure planner module with deterministic topological ordering, dependency/identity validation, case-insensitive output collision rejection and unit tests authored; Maven verification pending |
| WPF-004C | Deterministic planner and staging output | DAG, collision, failure and path-safety tests |
| WPF-004D | Trusted package verification boundary | Exact lock-coordinate resolution, bounded digest verification and independent publisher/attestation policy |
| WPF-004E | Isolated generation host | Restricted execution, immutable verified inputs, staging quotas, cancellation, cleanup and validation |
| WPF-004F | First backend provider (Quarkus candidate) | Generated source compiles and builds independently |
| WPF-004G | First frontend provider (Flutter candidate) | Generated Flutter project builds independently |
| WPF-004H | Contract/data/infrastructure/CI providers and distribution | Cross-provider conformance, signed repository integration and offline operation |

Do not mark an increment complete until implementation, tests and verification evidence are recorded in docs/ROADMAP.md.

## 13. Decisions to preserve

1. Canonical model is stable input; providers are replaceable translators.
2. Providers and template packs are separate, independently versioned artifacts.
3. Backend/frontend are independent first-class targets.
4. Multi-provider dependencies form a deterministic DAG with declared inputs/outputs.
5. Generation occurs in staging; never write directly into the developer's tree.
6. Output collisions fail closed without an explicit merge strategy.
7. WPF-003 ownership and three-way reconciliation govern updates.
8. Exact provider/template digests join existing lock/provenance mechanisms.
9. Generated applications run without Studio, Console or marketplace.
10. Provider execution is sandboxed and least-privilege.
11. Upgrades are explicit and previewed; no silent regeneration.
12. Runtime profile, entitlement, Studio mode and deployment topology remain separate.
13. Existing publish compiler, locks and extension platform are extended, not duplicated.
14. Proposed architecture is not reported as implemented or verified.


## Isolated generator execution host (WPF-004E)

The host security boundary, immutable package handoff, sandbox requirements, bounded wire protocol, staging/output policy, cancellation semantics, multi-tenant controls and adversarial conformance gates are specified in [Isolated Generator Execution Host](GENERATOR-ISOLATION-HOST.md). This is a design contract only; it does not claim an executable host or provider runtime exists.
