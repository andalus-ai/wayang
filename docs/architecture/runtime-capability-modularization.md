# Runtime capability modularization

## Status

Architecture decision and implementation boundary. This document does **not** claim that generated applications are physically feature-pruned yet.

## Current verified dependency shape

The current Maven graph has a broad runtime entry point:

`wayang-embed -> wayang-runtime`

The `wayang-runtime` POM directly depends on:

- `wayang-expression`
- `wayang-dmn`
- `wayang-business-process`
- `wayang-integration`
- `wayang-agent`

Those domain modules are therefore present transitively for every generated application that uses the existing `wayang-embed` entry point, regardless of the selected Studio design. The release artifact catalog mirrors this graph in `MODULE_DEPENDENCIES`. Its current lock is a lock of the Wayang-internal module graph, not a complete lock of all third-party Maven artifacts.

The existing definition-extractor SPI is already domain-owned: BPMN, DMN, Agent/Skill and Integration providers are packaged by their respective modules. That is a useful seam for modular runtime composition, but it does not by itself remove compile-time dependencies from `wayang-runtime`.

## Design decision

Do not solve this by deleting domain modules, shading or blindly tree-shaking classes. Preserve the existing modules and public entry points while adding independently selectable runtime capability modules.

The intended dependency direction is:

```
wayang-runtime-core
  ├── wayang-definition-spi
  ├── wayang-expression
  └── runtime contracts / composition SPI

wayang-runtime-bpmn       -> runtime-core + business-process provider
wayang-runtime-dmn        -> runtime-core + DMN provider
wayang-runtime-agent     -> runtime-core + Agent/Skill provider
wayang-runtime-eip       -> runtime-core + Integration provider + selected engine adapter

wayang-embed-core         -> runtime-core
wayang-embed-bpmn         -> embed-core + runtime-bpmn
wayang-embed-dmn          -> embed-core + runtime-dmn
wayang-embed-agent        -> embed-core + runtime-agent
wayang-embed-eip          -> embed-core + runtime-eip
```

Names above are proposed boundaries, not existing modules. Final names must be reconciled with the current source packages and public APIs before implementation.

The existing `wayang-runtime` and `wayang-embed` artifacts remain compatibility aggregators during migration. They must not be removed or silently narrowed in a way that breaks existing consumers. A future major release may redefine their default composition only through an explicit compatibility policy.

## Runtime composition contract

1. Domain modules contribute runtime handlers through typed, versioned provider SPIs. The runtime core must not import domain implementation classes.
2. Provider discovery is performed once when a runtime composition is created. The resulting registry is immutable for that runtime instance.
3. A published design is resolved against trusted server-side component descriptors and provider metadata. Imported workspace metadata is evidence to revalidate, never authority to add dependencies.
4. The release plan records exact capability IDs, provider IDs, versions, and required engine adapters.
5. Missing providers, incompatible provider versions, duplicate ownership, or unavailable required capabilities fail release planning; there is no silent fallback to a full runtime.
6. Runtime startup verifies that the installed provider set satisfies the signed/locked release requirements before executing the workspace.
7. Optional capabilities are not loaded merely because their classes happen to be present on the Studio or publisher classpath.

## Apache Camel boundary

Camel remains the EIP execution engine. The EIP capability module owns the Wayang Camel adapter and its provider declaration. Camel components (for example file, JDBC, Kafka, JMS, FTP/SFTP and AMQP) must be separate selectable capabilities where Camel's component packaging permits it.

A design using EIP IR but no Camel-backed engine adapter must not acquire Camel Core accidentally. A design selecting Camel Core must not acquire unrelated Camel component artifacts. Each Camel component selected by the design must contribute its exact Maven coordinates and transitive dependency closure to the release plan.

## Publishing and lockfile requirements

The current artifact lock is an internal Wayang-module graph. The next lock format revision must distinguish:

- Wayang modules selected by capability closure;
- external Maven coordinates, including transitive dependencies;
- effective scopes and optional/exclusion decisions;
- repository identity and resolved version;
- artifact checksum (SHA-256 at minimum);
- direct design roots versus POM declaration roots;
- resolver and lock format versions.

Resolution must use Maven Resolver (or an equivalent Maven-compatible resolver), not hand-parse POM files. It must apply Maven dependency mediation deterministically, reject unresolved version ranges and snapshots for reproducible releases unless policy explicitly permits them, and record the effective graph actually used for packaging.

A generated POM and a packaged distribution must be verified against the same resolved graph. The verification step must inspect the actual staged files and compare their coordinates/checksums with the lock and SBOM. Merely verifying the internal catalog is not proof of a minimal distribution.

## Migration sequence

### R1 — Extract runtime core

- Inventory all source-level references from `wayang-runtime` to domain packages.
- Move only domain-neutral execution contracts and orchestration into the new core module.
- Keep public class names and compatibility facades in the existing artifact where feasible.
- Add architecture tests preventing core-to-domain imports.

### R2 — Add domain runtime providers

- Move BPMN, DMN, Agent/Skill and EIP runtime handlers into independently published provider modules.
- Each domain module owns its provider implementation and `META-INF/services` declaration.
- Verify service discovery with isolated classpaths containing only the selected providers.

### R3 — Modularize embedding

- Add a small embed core and optional embed capability modules.
- Keep the existing `wayang-embed` aggregator compatible.
- Add generated application templates for the selected module set.

### R4 — Resolve the complete Maven graph

- Resolve external coordinates and transitive dependencies using Maven Resolver.
- Write immutable lock entries with checksums and repository provenance.
- Ensure direct POM roots and resolved transitive closure are consistent.

### R5 — Produce and verify thin distributions

- Stage only locked runtime artifacts plus generated application files.
- Generate SBOM, checksums, provenance and signatures.
- Verify no unlisted JARs are present and no locked artifact is missing.
- Exercise representative designs (BPMN-only, DMN-only, Agent-only, EIP/Camel-only, and mixed Agentic).

## Acceptance criteria

- A BPMN-only release does not contain DMN, Agent, or EIP provider modules unless its dependency graph requires them.
- A DMN-only release does not contain BPMN, Agent, or EIP provider modules unless required by an explicit dependency.
- An Agent-only release does not contain BPMN, DMN, or EIP provider modules unless required by an explicit dependency.
- An EIP/Camel-only release contains Camel Core and only the Camel components selected by the design.
- A mixed design contains the union of its selected capabilities, with shared dependencies deduplicated.
- Every staged JAR is present in the artifact lock and SBOM; every locked runtime artifact is staged.
- Existing compatibility artifacts continue to resolve for current consumers throughout the migration.
- Tests prove dependency selection using isolated Maven dependency trees and staged distribution contents, not only mocked catalog assertions.

## Explicit non-goals

- Do not use bytecode-level tree-shaking as the primary dependency selection mechanism.
- Do not load arbitrary user-supplied provider JARs into the trusted publisher classloader.
- Do not infer required capabilities from node display names or UI labels.
- Do not remove existing modules or compatibility APIs as part of this migration.
