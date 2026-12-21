# Publishing And Generators

> Extracted from the former root `AGENTS.md`. These are repository agent instructions; update the relevant section here rather than growing the root index.

## Project dependency graph and release resolution

Before changing release dependency analysis, read `docs/architecture/release-artifact-resolution.md` and `docs/RELEASE.md`.

- Reuse `ComponentRegistry`, `ComponentRequirements`, `ComponentLockfile`, `ReleaseArtifactCatalog` and `ReleaseArtifactResolver`; do not create a parallel component or artifact resolver.
- Keep three levels distinct: definition-to-component roots, component dependency closure, and Maven artifact closure.
- The project dependency graph is a deterministic, auditable projection of the component lock. Bind it to the component-lock digest and repeat its own digest in release metadata.
- Attribute component roots to the published definitions that select them. Keep connectors and artifact coordinates separate from domain document semantics.
- Attribute only schema-confirmed cross-definition/capability references: BPMN `AGENT_TASK` `config.agent` to `AGENT`; `BUSINESS_RULE_TASK` `config.model` to `DECISION`; `AGENT.skills[]` to `SKILL`; agent/skill tool `type` to a connector type; `EIP_TASK.config.pipeline` nested `call` steps to connector types; RAG connector `knowledge` and `embedder.type`; and file-storage connectors to the filesystem backend. Do not guess field names for other domain documents.
- Keep resolved references, unresolved references, and external capability references separate. Never turn a missing target into a resolved edge.
- Before packaging a release, reject unresolved required in-bundle references (`PROCESS_AGENT`, `PROCESS_DECISION`, `AGENT_SKILL`). Keep externally provisioned knowledge bases, embedding services and storage mounts as deployment prerequisites, not missing bundle definitions.
- Agent tool reference metadata may include connector type and tool name only; never copy tool configuration, secret/config placeholders, prompts, or credentials into the dependency graph.
- Connector-type attribution is not proof of connector implementation packaging. Reconcile those references with actual selected connector components before claiming a complete runtime closure.

- Never infer unused Studio editors or authoring dependencies as runtime requirements.
- The publisher's artifact lock is the internal Wayang coordinate contract. Generated POMs run CycloneDX `makeBom` at Maven `verify`; generated `scripts/verify-release-dependencies.py` reconciles the resulting compile/runtime SBOM's internal Wayang coordinates and internal dependency edges with `artifact-lock.json`. Do not claim this locks external repository provenance, evicted conflict candidates, signatures, or final container contents.
- The generated POM's direct Wayang dependencies must exactly match the artifact lock's `pomRoots` and use the shared `${wayang.version}` property. The lock's `roots` represent component-selected artifacts; `pomRoots` represent direct POM declarations. Use `ReleaseArtifactPomVerifier`; it is a root-consistency check, not a substitute for Maven effective dependency resolution.

## Atomic/composite extensions and release profiles

Before changing extension composition, connector reuse, package resolution, release profiles, generated deployment artifacts or Kubernetes deployment support, read [Atomic Extensions and Release Profiles](docs/architecture/ATOMIC-EXTENSIONS-AND-RELEASE-PROFILES.md) together with the extension-platform and generated-application architecture documents.

- Prefer small, independently versioned atomic extensions with one clear capability boundary. A PostgreSQL/pgvector connector is a reusable storage integration; it is not itself a complete memory product.
- Composite capability packs must declare and reuse exact atomic extension contributions through explicit versioned dependencies. They may add schemas, nodes, orchestration, policies, retrieval strategies and UI composition, but must not fork or duplicate an existing connector/client implementation.
- Keep package identity, contribution identity and deployable artifact identity distinct. One extension may contribute backend, declarative Studio metadata/UI, runtime adapters and/or worker artifacts; those artifacts may be packaged separately and selected independently for a target.
- Resolve a deterministic transitive closure from the published design. Include only selected executable components, connector implementations, engine adapters, worker images and runtime dependencies. Authoring-only editors, unused modes, catalogs, marketplace clients and unrelated connectors must not leak into generated runtimes.
- Distinguish a full Studio distribution, a generated application, and its deployment topology. Studio may be an integrated monolith; a generated application may be a self-contained monolith, a set of independently deployable services, or a cloud-native workload. These are separate artifacts and decisions.
- A monolithic generated application is a valid deployment option, not permission to bundle every Wayang module. It includes the selected business logic, required runtime and selected infrastructure adapters. External databases, brokers, identity systems and other services remain explicit deployment prerequisites unless an embedded implementation is deliberately selected and supported.
- Microservice generation requires explicit service boundaries and versioned contracts; do not equate a single HTTP service with arbitrary decomposition. Keep Studio and Wayang Console out of generated execution artifacts.
- Treat deployment profiles as reproducible build inputs. Record the selected profile, topology, exact extension/component versions and digests, artifact lock, configuration schema, secret references, resource requirements and provenance in the release manifest. Never package secret values or resolve mutable latest dependencies at runtime.
- Keep Kubernetes support as a deployment target behind the same release contract. A future operator may reconcile desired/observed state, rollout and health, but must not own workflow semantics or become a synchronous execution dependency. Do not add Kubernetes client/operator dependencies to standalone runtimes.
- Preserve target-specific loading constraints: Quarkus/native extensions are packaged at build time; arbitrary JVM class hot-loading is not implied; Flutter AOT UI code is not an arbitrary runtime-loadable plugin. Prefer declarative UI contributions or include executable UI packages during application build/assembly.
- Reuse the existing WayangExtension, PluginManifest, registries, component lock, artifact lock and publisher. Do not create a parallel plugin manager, dependency resolver or release manifest.
- When proposing a profile, state its artifact contents, external prerequisites, operational guarantees, startup/runtime footprint implications and verification evidence. A profile name alone does not prove minimality, HA, scaling or cloud-native support.

## Extension-to-release contract audit

Before changing PluginManifest, PluginRegistry, ComponentRegistry, ComponentLockfile, ReleaseArtifactCatalog, Publisher, generated release locks or deployment targets, read [Extension and Release Contract Audit](docs/architecture/EXTENSION-RELEASE-CONTRACT-AUDIT.md). It records the inspected current contracts, their actual integration gaps, compatibility constraints and required verification gates. Reuse the existing package/component/artifact resolution seams; do not create a parallel resolver or claim a runtime is minimal without checking the effective generated dependency graph.

## Studio-to-release implementation integration

Before changing Flutter Studio plugin manifests, Java definition/node/capability-pack providers, runtime plugin/component registries or publishing roots, read [Studio-to-Release Implementation Audit](docs/architecture/STUDIO-TO-RELEASE-IMPLEMENTATION-AUDIT.md). It records the inspected current call paths and integration gaps. Preserve the existing registry and publisher owners; connect them through explicit versioned mappings and end-to-end contract tests rather than introducing parallel registries or a second release compiler. Keep imported Studio metadata descriptive only: trusted JVM providers own executable identity, permissions and runtime availability. The Studio manifest-to-trusted-pack-to-published-definition-to-artifact-lock chain must be proven by tests before claiming full integration.

## Agent Package publication boundary

- New Agent Package publication flows must enter through `AgentPackagePublicationService`, which verifies the detached signature and package contents before calling the coordinated publisher.
- Do not add upload paths that call `AgentPackageArtifactStore.put(...)` followed by `AgentPackageArtifactCatalog.register(...)`; this bypasses the catalog-first reservation, lease heartbeat, read-back verification and fenced commit protocol.
- HTTP/API adapters must obtain trust from operator-managed configuration, enforce tenant and publisher authorization before reading/persisting uploads, bound request/archive sizes, and supply a lifecycle-managed heartbeat scheduler. Never accept trust keys or permissions from the uploaded package itself.
- Keep publication transport, trust administration, storage selection and scheduler lifecycle in the host/API layer; keep the portable verification/publication use case independent of Quarkus and HTTP.
- Automatic artifact garbage collection remains disabled until production publication wiring, crash recovery and the full publication/GC concurrency contract are verified.

## Source-generation lock safety

- Keep `wayang.lock.yaml` (the portable source-generation lock) separate from production release locks, runtime component locks and Maven artifact locks. Do not repurpose or silently migrate those formats.
- A source-generation lock pins exact provider/template package versions and SHA-256 digests, model snapshot digest, target selection and dependency order. It is reproducibility input, not proof of package authenticity or authorization.
- Resolve and authenticate package bytes and publisher provenance independently before execution; never trust a lock's digest or provenance reference without verifying the referenced bytes/attestation.
- Lock repository identifiers are logical configuration keys, not URLs or credentials. Never persist credentials, tokens, secret values, machine-specific paths or local absolute paths in a lock. Provider configuration is represented by a digest, not copied secret-bearing configuration.
- Reject unsupported lock versions, unknown schema fields, duplicate identities, missing dependency nodes and dependency orders that place consumers before prerequisites. Lock updates require explicit regeneration and review.
- The current Java lock model computes a canonical SHA-256 over normalized fields; serialization/parsing and filesystem application remain separate host responsibilities.

- The `wayang.lock.yaml` codec accepts only the documented lock fields and safe YAML primitives; reject duplicate keys, aliases, custom tags, oversized documents, unknown fields, malformed identifiers and unsupported lock versions. Keep parsing/serialization deterministic and bounded.
- A successfully parsed and digest-validated source lock is not a trust decision. Package bytes, signatures, publisher identity and provenance must be checked by a separate trusted resolver/verifier before any provider code is considered for execution.

## Agent Package publication host lifecycle

- Keep publisher trust opt-in: without the operator trust file, do not resolve the publication datasource, initialize artifact storage, or create a heartbeat scheduler.
- The REST host may compose the framework-neutral publication use case only when trusted publisher keys, a JDBC catalog datasource, and an explicit persistent artifact directory are configured.
- The host owns the publication heartbeat scheduler and must stop it during shutdown; the publisher may cancel only its own task and must never shut down the host scheduler.
- Keep fast composition tests independent of a database. The opt-in `AgentPackagePublicationRuntimeJdbcTest` must exercise schema initialization and signed publication through the REST-host composition against a disposable PostgreSQL database configured by `WAYANG_TEST_JDBC_URL`; never use a production database.
- Verify both the JDBC coordinate and filesystem object bytes after publication. Keep package IDs unique per integration-test execution so shared test databases do not collide.
- Do not expose publication over HTTP until an authenticated, bounded upload contract and storage/catalog failure behavior are reviewed. Do not enable automatic artifact GC as part of publication wiring.

## Offline release package installation

- `ReleaseOfflinePackageInstaller.install(...)` must copy the caller-supplied archive from one no-follow opened stream into a unique service-owned staging directory before verification. Enforce a compressed-byte ceiling during the copy.
- Verify and extract only that staged artifact; never reopen the caller-controlled source path between verification and extraction. Treat the staged bytes—not the potentially changing source—as the artifact of record, and require the complete signed-package verification to succeed.
- Clean the package-input staging directory on success and failure. Keep it separate from the extraction staging tree, and preserve atomic destination publication.
- The lower-level `ReleaseOfflinePackageVerifier.verify(Path, ...)` is an in-place verifier, not an immutable-snapshot API. Do not describe its returned path as stable for later consumption.
- A temporary directory protects against other OS principals only when the deployment's temp-directory permissions and service identity enforce that boundary. Do not claim isolation from processes running as the same service identity.
