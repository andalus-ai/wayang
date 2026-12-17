# Generator Provider Java SPI

> Status: initial Java contract implementation for WPF-004B. The SPI types exist in `wayang-generator-spi`; no provider registry, manifest loader, planner, sandbox, generator implementation or execution host is included yet.

## Module and dependency direction

`wayang-generator-spi` is a small Java 21 module with no Quarkus, persistence, transport, Studio, Core, or technology-generator dependency. Generator implementations depend on this module; the future generation host depends on it. It is deliberately separate from `wayang-runtime.WayangExtension`, which contributes runtime connectors, handlers and component metadata.

The SPI is Java-facing for the first implementation. Its data contracts use immutable records, byte-oriented canonical JSON and capability interfaces so a later out-of-process adapter can serialize the same concepts without exposing provider implementation classes as a wire protocol.

## Provider lifecycle

```text
verified package manifest + loaded provider
                 |
                 v
           identity()
                 |
                 v
          supports(request)
                 |
        unsupported | supported
                 | 
                 v
             plan(request)
                 |
       host validates plan against manifest,
       locked inputs and declared output allowlist
                 |
                 v
          generate(plan, context)
                 |
       host-controlled OutputSink writes
       to isolated staging and issues receipts
                 |
                 v
       validate(plan, report, read-only context)
                 |
                 v
       host validates receipts, reconciles and
       previews changes before any apply
```

### Main contract types

| Type | Responsibility |
|---|---|
| `GeneratorProvider` | `identity`, `supports`, `plan`, `generate`, `validate` lifecycle |
| `ProviderIdentity` | Runtime provider ID and SemVer; host matches it to verified manifest |
| `GenerationRequest` | Immutable model snapshot, target ID, canonical JSON config and available dependency artifacts |
| `SupportReport` | Explicit supported/unsupported decision with structured diagnostics |
| `ProviderPlan` | Provider-owned canonical JSON plan payload and concrete output declarations |
| `PlannedOutput` | Relative output path, artifact kind, ownership and reconciliation strategy |
| `GenerationContext` | Read-only dependency resolver, host-controlled output sink and cancellation |
| `GenerationReport` | Output receipts and diagnostics |
| `ValidationContext` | Read-only dependency/output readers and cancellation |
| `ValidationReport` | Validation result and diagnostics |

### Host-enforced rules

- The verified `GeneratorProvider` manifest remains authoritative for provider API compatibility, supported model/target declarations, dependency closure, capabilities, output patterns, permissions and resource ceilings.
- `identity()` must match manifest ID and package version. The host must reject duplicate identities and incompatible provider API ranges before invoking lifecycle methods.
- The host checks every planned output against the manifest's path pattern, artifact kind, ownership and reconciliation policy. A provider cannot expand its allowlist by returning a different plan.
- The host checks every write against the exact `ProviderPlan`; `OutputSink` implementations must reject unplanned paths, duplicate writes, path traversal, symlink escape, output-limit violations and writes after cancellation.
- Artifact resolution is read-only and restricted to content-addressed artifacts in the resolved generation plan. Implementations verify size and digest while streaming.
- Providers receive no project-root `Path`, arbitrary filesystem API, network client, secret resolver, release publisher or mutable source-project handle.
- Configuration, model documents and provider plan payloads are canonical JSON byte arrays. The SPI does not prescribe a JSON library or expose mutable maps.
- Providers check cancellation between bounded work units. The host remains responsible for hard process/resource termination; cooperative cancellation is not a sandbox.
- Diagnostics must be bounded and must not contain secret values, tokens or complete model/output payloads.

## Why this is not a remote protocol yet

The SPI has transport-neutral concepts and content-addressed artifacts, but Java interfaces and `InputStream` are local process APIs. Do not serialize Java objects or assume they can cross a process boundary. If isolation or language diversity requires remote providers, define a separately versioned protocol adapter with explicit framing, payload limits, deadlines, cancellation, error mapping and idempotency. Keep that protocol outside this SPI module.

## Extension and discovery

Provider implementations may publish `GeneratorProvider` using Java `ServiceLoader` in a future host. This milestone does not add a loader or dynamic installation. In particular, no claim is made that providers can be hot-loaded in Quarkus native images or that an in-process provider is safe for untrusted code.

## Conformance expectations

The module tests currently cover immutable byte/collection boundaries, provider identity syntax, duplicate model/output identifiers, unsafe relative paths and consistency between success flags and error diagnostics. Future host/provider contract tests must additionally cover manifest identity mismatch, unsupported API/model/target, plan allowlist violations, undeclared/duplicate writes, digest mismatch, cancellation, resource exhaustion, provider failure cleanup, deterministic outputs and validation failures.


## Intermediate artifact references

The provider plan can expose `ArtifactOutput` declarations that bind a stable plan-local artifact ID and kind to one concrete `PlannedOutput` path. `ArtifactInput` names the exact producer provider ID, artifact ID and expected kind. The planner verifies the producer is selected and declared as a required provider dependency, checks the artifact kind and backing file, and adds the producer-to-consumer edge to the combined dependency DAG. These references do not grant filesystem access or bypass the manifest output allowlist. Existing four-argument `ProviderPlan` construction remains source-compatible and creates an empty artifact input/output list.