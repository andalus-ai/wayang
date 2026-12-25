# Camel adapter instructions

- This module is the only module allowed to depend on Apache Camel.
- Do not add Camel types to Integration IR, Integration SPI, persistence, REST contracts, or Studio models.
- Compile only reviewed logical component/pattern IDs; never accept raw endpoint URIs, DSL, class names, scripts, or arbitrary Camel options from definitions.
- Fail closed for unsupported route graph shapes, expressions, endpoint options, secrets, retry/DLQ policies, and delivery guarantees.
- Keep network protocol components disabled until each has an explicit option schema, secret resolution, SSRF policy, and contract tests.
- Keep existing Wayang EIP execution operational until parity coverage and a migration decision are approved.
- Do not add Camel Quarkus without verified compatibility with Quarkus 4.0.2.
- Tests must use Camel Mock endpoints where possible and state what is not covered.

- Keep the CamelContext private to the adapter. Do not add public accessors, public producer/template handles, endpoint-URI invocation methods, or Camel types to public runtime signatures.
- Treat `IntegrationArtifact.tenantId` as a claim supplied by the trusted deployment caller, not proof of authenticated tenant identity. The adapter has no authentication principal and must not be described as enforcing tenant authorization.
- Any future invocation/deployment service must derive tenant identity from an authenticated, server-established execution context; never accept a caller-selected tenant ID as the authorization decision.
- Keep generated direct endpoints internal. Do not expose their URI or a shared CamelContext to REST, Studio, plugins, or untrusted application code.
