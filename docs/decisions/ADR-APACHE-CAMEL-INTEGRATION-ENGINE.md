# ADR: Apache Camel as Wayang's integration execution engine

- Status: Accepted
- Date: 2026-12-25
- Scope: Integration / ESB mode
- Related: [Engine-neutral connector architecture](../architecture/integration/ENGINE-NEUTRAL-CONNECTOR-ARCHITECTURE.md); [Camel EIP compatibility](../architecture/integration/CAMEL-EIP-COMPATIBILITY.md)
- Roadmap: [Integrations and EIP](../roadmap/INTEGRATIONS-AND-EIP.md)

## Decision

Adopt Apache Camel as the primary integration execution engine. Wayang owns canonical integration definitions, visual authoring, schema validation, tenant governance, packaging, deployment and product-level observability. Camel owns EIP execution, route lifecycle and protocol components. Gamelan remains the durable business-workflow engine; ordinary message routing must not create a Gamelan workflow run per message. Andalus remains the agent execution platform.

A Wayang-owned runtime SPI isolates the product domain from Camel types. The future wayang-integration-camel adapter compiles a versioned canonical Integration IR into allowlisted Camel routes. The existing wayang-integration executor remains during migration and is deprecated only after documented parity and compatibility gates pass.

## Runtime topology

1. Standalone JVM: Camel Core adapter for minimal integration-only deployments.
2. Quarkus: Camel Quarkus adapter only after an officially supported release is verified against the repository Quarkus 4.0.2 platform.
3. Gamelan: explicit delegation for long-running business processes, approvals and durable orchestration; not the default route executor.

Camel 4.24.0 supports Java 21 and 25. Its December 2026 release notes say Camel Quarkus is still scoping Quarkus 4 support for a subsequent release. This ADR does not authorize an unverified Camel Quarkus artifact.

## Initial SPI

wayang-integration-spi introduces IntegrationArtifact, IntegrationRuntime, IntegrationRuntimeProvider, RuntimeConfiguration, RuntimeDescriptor, DeploymentReceipt and DeploymentStatus. The artifact carries canonical JSON as an opaque payload until the schema is versioned and validated. It includes tenant, version, schema version and SHA-256 digest. Runtime implementations must reject unsupported schema versions and must never execute arbitrary user-supplied Camel DSL.

## Security requirements

- Definitions contain secret references, never secret values.
- Runtime configuration contains non-secret settings only.
- Component selection is allowlisted by runtime profile.
- Endpoint options are schema-validated; arbitrary URI strings are not accepted from untrusted definitions.
- Tenant identity is mandatory and propagated into deployment and operational records.
- Deployment is authenticated, authorized, audited and versioned.
- Logs and traces redact credentials and configured sensitive payload fields.

## Migration

1. Stabilize the runtime SPI.
2. Define canonical Integration IR and validation.
3. Implement Camel Core route compiler and runtime adapter.
4. Add component catalog and endpoint configuration schemas.
5. Port existing EIP examples into parity tests.
6. Add broker-backed integration, crash/recovery and multi-replica tests.
7. Add Quarkus integration when Camel Quarkus supports the platform baseline.
8. Migrate generated releases and Studio.
9. Deprecate the proprietary EIP executor only after parity, migration tooling and compatibility documentation are complete.

## Verification

This ADR and the initial SPI are groundwork, not a completed Camel runtime. No route compiler, Camel runtime adapter, Camel Quarkus extension or production delivery guarantee is claimed by this change.
