# Engine-neutral connector architecture

## Core rule

A Wayang connector is a logical integration capability, not a Camel component. The connector
SPI, Integration IR, Studio catalog and publisher must not require Apache Camel. Camel is one
optional execution adapter for EIP/ESB routes; native connector providers and future execution
engines remain first-class.

## Responsibility boundaries

| Layer | Owns | Must not own |
|---|---|---|
| Integration IR | Stable logical IDs, schemas, topology, mappings and policy references | Camel URI, Java class name, driver object or vendor SDK type |
| Connector SPI | Connector metadata, operations, tenant-scoped invocation/result and lifecycle | Execution-engine route DSL or global credentials |
| Connector implementation | Protocol/client integration and operation behavior | Tenant selection from untrusted payload or arbitrary runtime selection |
| Execution runtime SPI | Artifact deployment, status, recovery and engine lifecycle | Connector-specific vendor behavior |
| Engine adapter | Translation from engine-neutral IR/connector contracts to its execution plan | Canonical ownership of connector identity or Studio semantics |
| Extension registry | Trusted provider discovery, versions, dependencies and capabilities | Workflow-controlled class loading or artifact downloads |
| Publisher | Dependency closure, compatibility, provenance and reproducible artifact assembly | Shipping every connector/engine dependency by default |

## Provider types

1. `IntegrationRuntimeProvider` creates an execution engine instance. Examples include the
   Apache Camel adapter, a future native Wayang engine, or a custom engine.
2. `IntegrationConnectorProvider` contributes one or more logical connectors. A provider may
   use a native SDK, HTTP client, JDBC driver, proprietary protocol, Camel adapter, or another
   implementation. Camel is optional.
3. `IntegrationExtensionProvider` declares versioned metadata and contribution categories.
   EIP compilers, processors, triggers, actions, storage, authentication and agent tools should
   receive their own narrow contracts rather than one universal plugin interface.

A connector can be used directly by a native runtime or adapted by an engine provider. An engine
provider may choose to wrap a connector as an internal route endpoint, but this is an adapter
decision and must not leak into the connector descriptor or Studio model.

## Invocation contract

The current SPI provides immutable connector descriptors, operation schemas, tenant-scoped
configuration, asynchronous invocation and result envelopes. The shared payload is opaque bytes
with string metadata; this avoids assuming HTTP, Kafka, JMS, Camel Exchange or JDBC semantics.
An invocation includes correlation, idempotency and deadline metadata. Secret references are
opaque IDs only; secret resolution remains a trusted deployment/runtime responsibility.

The registry enforces configured-tenant equality, operation allowlisting, deadlines and
non-null results. Connector implementations still own protocol-specific timeout propagation,
resource limits, retry semantics, backpressure, cancellation and idempotency guarantees. Those
semantics must be declared explicitly before a publisher or runtime can safely enable automatic
retries or parallel execution.

## Extension compatibility

Every extension declares a stable ID, semantic version, extension API version, Wayang API
compatibility interval, contribution kinds, capabilities and dependencies. Registry creation
fails on duplicate IDs, incompatible API versions, missing required dependencies, incompatible
dependency ranges and dependency cycles. Registration is deterministic and immutable.

ServiceLoader and explicit application wiring are trusted-code installation mechanisms, not
sandboxing. Tenant-controlled definitions must never supply Java class names, Maven coordinates,
classloader paths, URLs or raw engine DSL. Production distribution still requires signed
artifact provenance, SBOM/license checks, dependency convergence, isolation, resource quotas,
health checks, rollout/rollback and migration policy.

## Studio and publishing implications

Studio should consume provider descriptors and operation schemas to render connector palettes,
configuration forms, validation, documentation and capability-aware node choices. It should
not need Camel libraries to display or configure a connector. The publisher should resolve only
the selected connector providers and execution engine, compute transitive dependency closure,
and emit a reproducible minimal artifact. A connector declaration alone must not cause all
provider implementations or engine runtimes to be bundled.

## Compatibility and evolution

The SPI is additive and separate from existing Integration IR schema evolution. Existing runtime
providers and Camel route compilation remain supported. New connector and engine implementations
must be testable without Apache Camel on the test classpath. Cross-engine conformance tests should
verify the same logical operation contract, tenant isolation, error mapping, deadline behavior,
and idempotency declarations.
