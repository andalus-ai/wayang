# Camel Runtime Extensibility and Execution Boundaries

## Purpose

Wayang owns the Integration IR, validation, governance, deployment identity, release selection and lifecycle contracts. Apache Camel is an execution provider for the EIP/ESB integration mode. It is not the definition model, plugin manager, control plane, agent runtime or durable business workflow engine.

This separation allows the same Wayang application to combine Camel integration routes with Andalus agent invocations and, where durable orchestration is required, Gamelan workflows without making Camel the execution engine for every node.

## Runtime provider boundary

The engine-neutral API is in wayang-integration-spi:

- IntegrationRuntime is the lifecycle contract.
- IntegrationRuntimeProvider creates a runtime from non-secret, trusted configuration.
- IntegrationRuntimeProviderRegistry discovers trusted classpath providers with Java ServiceLoader or accepts providers explicitly supplied by application wiring.
- Provider IDs are stable lowercase identifiers. Duplicate IDs and malformed IDs fail registry construction.
- Runtime creation rejects null or invalid provider results. Provider discovery is from a trusted class loader; a workflow definition cannot supply a class name, provider implementation, JAR URL or plugin coordinate.

This registry is a startup/classpath extension point. It does not provide hot installation, classloader isolation, artifact verification, signature verification or safe unloading. Those belong to the separately governed extension installation and release lifecycle.

## Camel adapter boundary

Only wayang-integration-camel may depend on Apache Camel. CamelContext, RouteBuilder, Camel endpoint URIs, processors, predicates and Camel model types remain private implementation details. Integration IR, Integration SPI, API contracts, persistence and Studio remain engine-neutral.

The compiler must accept only typed logical endpoint and pattern IDs with validated properties. It must never accept raw Camel URIs, DSL fragments, scripts, class names, arbitrary component options or workflow-supplied plugin code.

The Camel adapter has an immutable `CamelExtensionRegistry` and a declarative
`CamelRuntimeExtension` contribution contract. It centralizes logical endpoint/EIP identifiers
and rejects duplicate ownership. Declarative contributions alone are not executable.

Executable endpoint components are installed through `CamelEndpointAdapterProvider`. A provider
declares a stable provider ID/version, one logical component ID and its supported endpoint roles.
It receives a typed `EndpointDefinition` plus tenant/deployment-scoped identity, validates
configuration and administrator-owned policy through `validateEndpoint`, and constructs the Camel
URI itself. Network providers must enforce egress/SSRF policy there; credentials must use a
governed secret boundary and never be copied into URI text. The compiler never accepts a raw
Camel URI from the Studio definition. Provider URIs are checked for a matching component scheme,
control characters, embedded user information, credential-like query parameters and fragments.
Provider implementations are loaded only from the trusted application classpath using Java
`ServiceLoader`, or supplied explicitly by host wiring. Register providers in
`META-INF/services/tech.kayys.wayang.integration.camel.CamelEndpointAdapterProvider`.

The runtime descriptor advertises installed endpoint providers and executable custom EIP
pattern IDs. Third-party EIP compilers implement `CamelEipPatternCompiler`, declare a stable
compiler ID/version and one or more custom logical pattern IDs, and are discovered from the
trusted application classpath using Java `ServiceLoader` or supplied through explicit host
wiring. Register them in
`META-INF/services/tech.kayys.wayang.integration.camel.CamelEipPatternCompiler`.

A pattern compiler owns the complete route containing its custom pattern IDs. A route cannot
mix custom pattern IDs owned by different compiler providers; this avoids ambiguous ownership
of route topology and delivery semantics. The compiler receives typed Integration IR, a
tenant/deployment-scoped endpoint resolver and compiler-assigned route/source identities. It
must validate all custom properties, resolve endpoints only through the context, enforce
resource and security policy, and return the immutable Camel execution plan. Provider output
cannot change the route ID or source URI assigned by Wayang. Third-party compilers cannot
override built-in pattern IDs. Providers are trusted application code; this SPI does not make
untrusted or workspace-installed code safe.

The trusted custom-pattern SPI is distinct from the internal built-in compiler strategy layer.
Routing-slip and dynamic-router compilation are now separate built-in implementations, with
endpoint resolution, deployment-scoped route identity and error-policy validation supplied by
a narrow immutable compilation context. This is an incremental extraction: linear send/transform,
filter/CBR, multicast/recipient-list and file/database routing still have dedicated follow-up
extraction work. Built-in strategies remain reviewed application code and cannot be overridden
by third-party providers. Endpoint secret references remain rejected until a governed
credential-resolution contract is wired into the provider boundary.

The current adapter is deliberately closed and narrow:

- Direct endpoints and wayang.send.
- Content-based routing using the reviewed HEADER_EQUALS expression.
- String transformations and bounded JSON object mapping.
- Filtering using HEADER_EQUALS.
- Multicast and recipient-list with bounded recipient count and explicit timeout/parallel options.
- Routing slip and dynamic router with deployment-scoped endpoint allowlists and bounded hop counts.
- Policy-governed file read/write endpoints through FileStoragePolicyResolver. File consumers are currently restricted to linear send routes; file producers are supported as linear and fan-out destinations. File consumers cannot be combined with CBR, multicast/recipient-list, routing slip or dynamic router, and file producers are rejected as routing-slip, dynamic-router or CBR destinations until their delivery contracts are implemented.

These are compiler/runtime capabilities, not claims of complete Apache Camel EIP parity. The compatibility inventory in CAMEL-EIP-COMPATIBILITY.md remains authoritative for the exact supported subset and gaps. Unsupported patterns and graph shapes fail closed.

## Compilation and execution pipeline

The intended compilation stages are:

1. Parse canonical Integration IR and verify artifact metadata/digest.
2. Validate schema version, endpoint roles, pattern contracts and graph structure.
3. Resolve logical endpoint references against trusted endpoint providers and operator policy.
4. Resolve pattern semantics and resource limits.
5. Produce an immutable compiled plan with no caller-controlled Camel URI or DSL.
6. Install the plan into a runtime-owned CamelContext.
7. Record deployment receipt, route IDs and lifecycle state for safe undeploy/recovery.

The compiler must keep graph validation separate from Camel route rendering. Future pattern compilers should be registered by stable pattern ID and should return typed plan fragments; they must not gain arbitrary access to CamelContext or bypass policy validation.

## Runtime dispatch and lifecycle invariants

Each compiled route selects exactly one execution mode: file polling, fan-out, dynamic routing, routing slip, content-based routing or linear actions. The runtime must not append a generic target dispatch after a selected EIP mode, as that can duplicate message delivery.

- Runtime capability descriptors must reflect configured providers and policy resolvers. A file capability is absent when no FileStoragePolicyResolver is configured.
- Deployment is idempotent for the same tenant/integration/version/digest. A different digest for an active identity is rejected.
- Generated Direct endpoint IDs are opaque and scoped by tenant, integration, deployment and logical endpoint.
- Deployment and route cleanup are serialized under the runtime lifecycle lock. Partial cleanup must be retryable.
- File source delivery currently uses an in-memory de-duplication ledger. It is bounded and process-local; it is not a durable checkpoint and does not provide crash-safe exactly-once delivery. Persistent cursor/claim/ack semantics, poison-file handling and restart recovery remain open.
- Retry is limited to explicitly classified transient IntegrationFailureException causes. Do not infer transience from generic exceptions or message text.
- No Kafka, JMS, AMQP, HTTP or other network endpoint is enabled merely because Camel provides a component. Each requires a typed endpoint contract, trusted policy/secret resolution, SSRF and network egress controls where applicable, and focused contract tests.

## Cross-mode agentic interoperability

Camel should invoke an agent through an engine-neutral Wayang invocation contract and an Andalus adapter. The contract must carry authenticated tenant context, authorization scope, correlation/trace identity, typed input/output schemas, timeout, cancellation and idempotency metadata. Camel must not host agent loops, model clients, memory stores or tool execution itself.

An integration flow may trigger an agent, route based on a typed agent result, invoke multiple agents, aggregate their structured outputs or send failures to a governed dead-letter process. The agent execution remains owned by Andalus. Durable multi-step business orchestration remains owned by Gamelan.

## Dependency and release selection

A Studio design selects logical capabilities and runtime adapters, not Maven coordinates or Camel component URIs. Trusted EngineAdapterDescriptor metadata contributes runtimeProviderIds to WorkspaceReleaseDependencyResolver output; the release bundle records those selected IDs separately from general engineAdapterIds. For example, the Camel engine adapter contributes apache-camel-core, which the release artifact catalog maps to wayang-integration-camel. The selected provider IDs and their artifact roots are recorded in the artifact lock, and only selected provider artifacts are added as direct generated-POM roots. Trusted build-time extension contributions can add further provider-to-artifact mappings without allowing workspace data to install providers.

Release resolution must compute the complete transitive dependency closure, mediate versions, validate repository provenance and checksums, and emit an artifact lock and SBOM. The base wayang-embed -> wayang-runtime Maven dependency graph still brings the DMN, EIP and agent modules today; pruning those feature modules requires the separate runtime-handler adapter extraction and is not claimed complete by this provider-selection change.

Generated applications must not inherit Studio or control-plane dependencies. An HTTP-only integration must not pull Kafka/JMS drivers; a remote-agent integration must not pull local inference runtimes. Thin distributions and containers should include only the resolved runtime capabilities. Bytecode tree-shaking is not a substitute for artifact-level dependency selection because Camel and extensions may use ServiceLoader, reflection, serializers and runtime metadata.

## Verification gates

Do not call the Camel adapter production-ready until:

- The full Maven reactor and focused Camel/SPI tests pass on the supported JDK baseline.
- Every advertised capability has IR validation, compiler coverage and runtime conformance tests.
- File and network delivery/acknowledgement/recovery semantics are explicitly tested.
- Tenant authorization is enforced by the authenticated application-service boundary, not inferred from IntegrationArtifact fields.
- Startup provider discovery, duplicate rejection and compatibility checks are tested.
- Release artifacts contain only selected dependencies and have reproducible locks, SBOMs, signatures/provenance and clean-install verification.
