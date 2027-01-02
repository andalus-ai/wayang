# Agent Builder connector tools, skills and release lifecycle

> Status: **partially implemented**. Wayang exposes registered connector types as agent/skill tool types, supports tool definitions in agents and skills, expands skills into agent prompts/tools, and carries published AGENT/SKILL definitions in release bundles. The runtime has an additive, versioned connector-operation descriptor SPI, deployment-level catalog builder, and publish-time binding validator. OAuth connection discovery, operation-aware scope eligibility, and project-scoped connection references are implemented service primitives. Binding validation is not yet wired into every publish endpoint; invocation-time enforcement, release-time operation locks, and generated-runtime pruning remain unfinished. See [Agent Builder mode](modes/AGENT-BUILDER.md), [release behavior](../RELEASE.md), and [extension marketplace](EXTENSION-PLATFORM-AND-MARKETPLACE.md).

## 1. The core rule

A connector is an integration capability. In Agent Builder, its approved operations are exposed through the agent tool contract. The connector implementation is shared with Integration / ESB; Agent Builder must not implement a second HTTP/Kafka/SaaS client for the same external system.

A connector can therefore have two authoring projections:

- **Integration / ESB:** a visual node/endpoint/processor with typed inputs and outputs, suitable for deterministic workflow composition.
- **Agent Builder:** one or more named, typed tools that the model may request, subject to the agent's allow-list, policy and approval rules.

These are two uses of the same connector capability, not two independent connector implementations. A tool call is not a workflow node and must not be routed through a second durable workflow engine.

## 2. Definitions and ownership

| Concept | Meaning | Owner |
|---|---|---|
| Connector type | Reusable implementation and protocol adapter (e.g. Slack, GitHub, HTTP, database) | Connector / capability extension |
| Connection | Tenant/project-scoped configured instance, with credential references and connection status | Wayang connection/configuration service |
| Operation | A named action or read operation exposed by a connector instance/type, with input/output schema and policy metadata | Connector descriptor/provider |
| Tool binding | Project/agent-scoped selection of one operation, stable tool name, schema and configuration references | Agent definition |
| Skill | Reusable instructions and optional tool bindings describing when/how to use capabilities | Skill definition |
| Tool broker | Runtime enforcement and invocation of an explicitly allowed tool binding | Agent runtime adapter |
| Release capability lock | Exact connector/extension/runtime dependencies required by the released agent | Release compiler / packager |

A connection is not itself a tool permission. Connecting a GitHub account must not silently grant every GitHub operation to every agent. The author chooses the operations and permissions; runtime policy still enforces tenant, principal and resource scope.

## 3. Discovery and authoring lifecycle

The target authoring sequence is:

1. Install or enable a connector/capability pack in the design environment.
2. Create a connection in the intended tenant/project scope. Complete OAuth/API-key setup through the secret manager; test the connection without exposing credential values.
3. Ask the connector's descriptor provider to discover available operations for that connection and its granted scopes.
4. Normalize discovered operations into stable descriptors: connector ID/version, operation ID/version, display name, description, input/output JSON Schema, read/write classification, required scopes, idempotency/side-effect metadata, and supported runtime targets.
5. Filter the catalog by the current connection, tenant, project, mode, permission and compatibility. Do not expose operations the connection cannot perform.
6. The author searches/selects a tool directly or through a skill-oriented suggestion (e.g. a CRM skill suggests customer lookup/update operations). A skill is a discovery and instruction aid, not an authorization grant.
7. The agent definition stores explicit tool bindings and skill references. The selected tool names and schemas are what the model receives.
8. Validate that each binding resolves to a supported connector operation, that the configured connection is in scope, and that required permission/approval policies are declared.

### Discovery architecture

```mermaid
sequenceDiagram
  autonumber
  actor Author
  participant Studio as Agent Builder Studio
  participant Conn as Connection Registry
  participant Discover as Connector Descriptor Provider
  participant Catalog as Tool Catalog
  participant Skill as Skill Catalog
  Author->>Studio: Connect CRM account
  Studio->>Conn: Save connection + secret references
  Studio->>Discover: Test connection and discover operations
  Discover->>Conn: Resolve scoped credential reference
  Discover-->>Studio: Operation descriptors + granted scopes
  Studio->>Catalog: Register scoped, versioned descriptors
  Author->>Skill: Search "customer support" skill
  Skill-->>Author: Skill instructions + required tool capabilities
  Author->>Studio: Select skill and approve tool bindings
  Studio->>Studio: Validate operation, schema, scope and policy
  Studio->>Studio: Save agent + skill references + tool allow-list
```

Discovery is a design-time operation. It must not require the model to probe arbitrary connector endpoints at runtime. Refreshing discovery can detect removed/changed operations; it must produce compatibility diagnostics and never silently widen an agent's permissions.

## 4. Skill and tool contract

A skill should contain reusable instructions and references to the capabilities it needs. Prefer stable connector operation references over copying connector implementation configuration into every skill. A project/agent binding supplies the selected connection and secret/config references.

Illustrative target document (not a claim that this exact schema is implemented):

```yaml
id: customer-support
name: Customer support
version: 2.1.0
instructions: |
  Look up the customer before answering account-specific questions.
  Never update a customer record unless the user explicitly requests it.
requires:
  tools:
    - connector: com.example.crm
      operation: customer.get
      version: "^2.0"
      access: read
    - connector: com.example.crm
      operation: customer.update
      version: "^2.0"
      access: write
      approval: required
```

An agent/project binds those requirements to concrete tools:

```yaml
skills:
  - customer-support
tools:
  - name: find_customer
    connector: com.example.crm
    operation: customer.get
    connectionRef: project.crm
    inputSchemaRef: com.example.crm/customer.get@2.0
    policyRef: crm-read
  - name: update_customer
    connector: com.example.crm
    operation: customer.update
    connectionRef: project.crm
    inputSchemaRef: com.example.crm/customer.update@2.0
    policyRef: crm-write-with-approval
```

The current implementation's agent/skill tool document uses `name`, `type`, `config` and `parameters`; `SkillExpander` merges skill instructions and tool definitions into the loaded agent. An explicit operation/connection binding is now represented additively under the existing `config.binding` object, without changing the `AgentSpec.Tool` constructor or legacy tool shape:

```yaml
tools:
  - name: search_mail
    type: gmail
    config:
      binding:
        operationId: gmail.search
        operationVersion: "1.2.0"
        connectionRef: project.mail
```

`AgentToolBinding` parses this object into a typed, identifier-only reference. Unknown fields, missing identifiers, malformed values and credential-like extra fields are rejected. Existing non-OAuth tools without this object remain loadable for compatibility. `AgentToolBindingValidator` validates exact descriptor identity/version, tenant/project ownership, connected status, OAuth provider compatibility and required scopes; it is a publish-time validation primitive and must be invoked by the publish orchestration before artifact creation. It does not persist credentials or grant runtime access. Do not create a second competing tool schema.

Rules:

- Tool names exposed to the model are stable within the agent and unique after skill expansion.
- Skill requirements do not automatically grant tools. The project author must bind and authorize each required capability.
- Resolve `connectionRef`, secret references and config references at invocation time; never copy credential values into skills, agent documents, release bundles, prompts or logs.
- Skills may recommend tools; the agent allow-list is the final capability boundary.
- Write/destructive operations require explicit permission and may require human approval. Approval is an executable runtime policy, not only a prompt instruction.
- Bind connector, operation and schema versions. Breaking operation changes require a new version and release validation.
- Reject missing/ambiguous bindings and duplicate tool names; do not silently substitute another connector or operation.

## 5. Runtime invocation

The model sees only the selected tool names, descriptions and input schemas. The runtime resolves a tool call to the immutable binding, rechecks authorization and connection availability, obtains credentials from the secret provider, and invokes the connector operation.

```mermaid
sequenceDiagram
  autonumber
  participant Agent as Andalus agent adapter
  participant Model as Model provider
  participant Broker as Wayang tool broker
  participant Policy as Tool policy / approval
  participant Secrets as Secret provider
  participant Connector as Connector runtime
  Agent->>Model: Prompt + explicitly allowed tool schemas
  Model-->>Agent: Tool call(name, arguments)
  Agent->>Broker: Invoke(name, arguments, tenant, run context)
  Broker->>Broker: Resolve immutable tool binding
  Broker->>Policy: Authorize operation + resource + side effect
  alt Approval required
    Policy-->>Broker: Await/deny according to supported execution mode
  else Allowed
    Policy-->>Broker: Permit
  end
  Broker->>Secrets: Resolve connection credential reference
  Secrets-->>Broker: Short-lived credential material
  Broker->>Connector: Invoke operation with bounded deadline
  Connector-->>Broker: Typed result / typed error
  Broker->>Broker: Redact and bound output; record audit metadata
  Broker-->>Agent: Tool result
  Agent->>Model: Continue with bounded tool result
```

Do not assume a short synchronous agent request can pause for human approval. If approval is required, use a supported durable orchestration path (Gamelan / human task integration) or return a typed approval-required outcome. Never silently execute a write operation without approval because the current runtime cannot pause.

The broker must enforce tenant/project identity, operation scope, egress policy, timeout, payload limits, rate limits, idempotency where meaningful, cancellation and audit. Tool outputs are untrusted data: redact secrets/PII according to policy and defend against prompt injection in returned content.

## 6. Release compilation and packaged runtime

A release is a closed, immutable capability set, not a pointer back to the design-time Studio.

The release compiler must walk the published definitions and compute the transitive closure of:

- process and agent definitions selected for the release;
- referenced skills and their pinned versions/digests;
- selected tool bindings and exact connector operation/schema versions;
- connector/capability extension artifacts and their transitive runtime dependencies;
- model/provider declarations and external service requirements;
- secret/config/OAuth connection references (identifiers only);
- policies, approval requirements and runtime configuration schemas.

It then writes a deterministic release manifest/lock containing exact versions, content digests, compatibility and target placement. Runtime dependencies are packaged into the standalone runtime or its pinned worker/container references. Design-time editors, palettes, unused connectors and unused skills are excluded.

### Release flow

```mermaid
sequenceDiagram
  autonumber
  actor Author
  participant Publish as Publish validator
  participant Compiler as Release compiler
  participant Lock as Capability resolver
  participant Store as Artifact repository
  participant Runtime as Generated runtime
  Author->>Publish: Publish agent/project
  Publish->>Publish: Validate skill refs and tool bindings
  Publish->>Compiler: Compile selected release roots
  Compiler->>Lock: Resolve connector/operation and skill dependency closure
  Lock-->>Compiler: Exact versions, digests, target dependencies
  Compiler->>Compiler: Reject unresolved or incompatible capabilities
  Compiler->>Store: Store immutable release bundle and lock
  Runtime->>Store: Fetch pinned release artifacts
  Runtime->>Runtime: Verify digest/signature and compatibility
  Runtime->>Runtime: Activate only packaged capability set
  Runtime->>Runtime: Resolve secret/config refs from deployment environment
```

The generated runtime must:

- execute without Studio, marketplace, public catalog or Console availability;
- contain the selected skills and tool definitions, and only the required connector runtime implementations/dependencies;
- use exact immutable versions/digests; never resolve `latest` at startup;
- receive credentials through environment/secret-provider references at deploy/runtime, not package bytes;
- validate required connections/secrets/config at deployment or startup and report actionable missing-binding diagnostics;
- enforce the same operation-level authorization and policy after deployment;
- preserve the tool schema and behavior pinned at release time; a changed connector operation requires a new release;
- support offline packaging when all required artifacts are available and the target supports them.

The existing release path already carries published AGENT/SKILL definitions; `SkillsReleaseTest` verifies that skill instructions and skill tools are available in the embedded runtime. `docs/RELEASE.md` also documents connector types named by agent tools being wired into the release. However, the full per-agent minimal connector dependency closure, connected-account operation discovery, and operation-level version lock described above are not yet complete. Keep this gap visible until release compiler tests prove it.

## 7. Security and lifecycle

- Connection credentials are tenant/project-scoped secret references. Package only opaque reference names and required scopes, never values.
- A runtime identity must not inherit Studio author permissions. Deployment identity and tool policy must be explicitly provisioned.
- Re-check authorization on every invocation; design-time discovery is not a durable grant.
- Separate read, write, delete, admin and event-subscription operations.
- Record connector ID/version, operation ID/version, connection reference, actor/tenant, agent/run/correlation IDs, policy outcome and duration. Do not log credentials or raw sensitive payloads.
- Revoke/rotate credentials independently of the release artifact. A revoked connection must fail closed without rebuilding the package.
- Removing a tool/skill or upgrading a connector requires validation of dependent agents/releases. Published releases remain reproducible; revocation policy may block activation of compromised artifacts.
- Retain package artifact references for installed agents and releases. Do not garbage-collect artifacts while any live project/release/deployment lock references them.

## 8. Current implementation versus target

| Capability | Current state |
|---|---|
| Registered connector types exposed as tool types | Implemented via `ToolCatalog` and `GET /api/v1/catalog/tools` |
| Versioned operation descriptor SPI and deployment catalog builder | Implemented as `ToolOperationDescriptor`, `WayangExtension.toolOperations()` and `ToolOperationCatalog`; currently an extension contract only, with no built-in operation declarations or connection-aware REST endpoint |
| Built-in tool authoring metadata | Implemented for `http`, `graphql`, `mcp`, `slack`, `teams`, `discord`, `telegram`, `twilio`, `github`, `linear`, `smtp`, `resend`, `gmail` (search), `notion`, `airtable`, `todoist`, `trello` (and `rag-search` from the knowledge extension); other connectors are listed by name only. Templates for tools with outward side effects start with `needsApproval`; allow-lists and ids are placeholders the author must replace |
| Tools declared directly on agents and skills | Implemented |
| Skill instruction and tool expansion into agent | Implemented and covered by unit/release tests |
| Published AGENT/SKILL definitions in release bundle | Implemented |
| Connector type wiring for agent tools in release | Implemented for AGENT and SKILL tools, including a connector from an optional module (`PublishTest`: a skill's `slack` and `image-generate` tools put the connectors and the module in the generated project, both targets); see `docs/RELEASE.md`. A tool type that is not a registered connector is skipped silently by the release compiler today |
| Connected-account operation discovery with granted-scope filtering | Implemented service primitive; operation-aware filtering uses the descriptor's required scopes |
| Versioned operation descriptors | Implemented as a connector extension SPI; agent-document bindings exist; release schema/version pinning and invocation enforcement remain planned |
| Project-scoped OAuth connection aliases | Implemented service + JDBC persistence + REST endpoints; explicit project permission checks and live connection-state resolution; not yet wired into publish/runtime authorization |
| Skill-to-tool requirement resolution and binding UI | Partly implemented: `requires: [{type}]` on a skill is checked against the agent's bound tools (connector type level; no operation, version or connection checks); a binding UI that proposes tools for unmet requirements is planned |
| Minimal per-release connector/extension dependency closure | Planned |
| Runtime secret injection and per-operation authorization for every connector | Must be verified per adapter; not implied by catalog visibility |

### OAuth connection scope eligibility (implemented service primitive)

`OAuthService.eligibleConnections(principal, provider, requiredScopes)` returns a minimal connection projection only for the caller's tenant, the requested provider, connections in `CONNECTED` state, and connections whose consented scope set contains every required scope. It requires `SECRET_LIST`, rejects empty or provider-disallowed requirements, excludes pending/revoked connections, and does not expose client-secret references or token values.

This is a connection-eligibility filter, not an operation invocation grant. `OAuthProviderBindings` explicitly maps the OAuth-backed connector types `gmail`, `gcal` and `gsheets` to the `google` provider; the operation descriptor supplies the exact required scopes. Unknown connector types fail closed. Project-level connection ownership aliases are now implemented; persisted agent-to-connection binding validation and invocation-time authorization are still not implemented. The operation catalog must not be exposed as user-visible available operations until those bindings and checks exist.

### Project-scoped connection references (implemented foundation)

A tenant OAuth account can now be explicitly attached to a project through a stable alias, for example `project.mail`. The registry stores only `(tenantId, projectId, reference, connectionId)` plus audit timestamps/actor; it does not duplicate OAuth credentials, refresh tokens, access tokens or client-secret values.

- REST: `GET /api/v1/projects/{projectId}/oauth-connections`, `POST /api/v1/projects/{projectId}/oauth-connections` with `{ "reference": "project.mail", "connectionId": "mail-account" }`, and `DELETE /api/v1/projects/{projectId}/oauth-connections/{reference}`.
- Bind/delete require project-scoped `SECRET_MANAGE`; list requires project-scoped `SECRET_LIST`. Tenant-wide grants continue to apply through the normal principal permission model.
- A binding can only target an existing, connected OAuth account in the caller's tenant. Alias uniqueness is per tenant + project; the same tenant account may be explicitly reused in another project.
- Resolution checks the project, alias and current OAuth connection status on every lookup. Missing, deleted or revoked accounts resolve as unavailable; they never become a usable credential by virtue of the stored alias.
- JDBC persistence uses composite tenant/project and tenant/connection foreign keys with cascade cleanup. In-memory storage performs explicit cleanup from project/account deletion paths.
- The API returns connection identifiers, provider, granted scope names and status only. Runtime code must still validate the exact operation's required scopes and enforce authorization at invocation time.

This registry is a project ownership/reference layer, not an OAuth credential store and not an operation grant.

The REST/application layer provides `ProjectConnectionBindingResolver`, an adapter from `ProjectConnectionService` to the runtime validator's `ConnectionResolver` contract. It maps only the registry's live, connected metadata projection into the validator snapshot. This keeps `wayang-runtime` independent of OAuth persistence and API implementation types. The adapter does not grant invocation access or make the validator run automatically.

The agent definition publication boundary now invokes a publish-time binding check before freezing an AGENT draft into an immutable version. The REST composition root supplies the deployment's enabled operation descriptors and project-connection resolver. OAuth-backed or explicitly-bound tools fail closed when the definition has no project, the publisher lacks project `SECRET_LIST`, the operation/version is unavailable, or the live project connection is missing, disconnected, provider-incompatible or under-scoped. Embedded `WayangApi` deployments that do not supply this integration also fail closed for OAuth-backed and explicitly-bound tools. The runtime now has a fail-closed invocation gate in both the direct LLM tool loop and the approved-action connector path. OAuth-backed tools without explicit operation/connection bindings are refused, and explicitly-bound tools are refused unless an `AgentToolInvocationAuthorizer` is installed with trusted tenant/project context. Once authorized, the runtime resolves the access token from the resolved OAuth connection id rather than trusting the tool's authored `accessToken` reference. The REST host still needs to wire the concrete live resolver/policy and propagate the agent's trusted project context; until that is done, bound/OAuth calls remain blocked rather than falling back to stale credentials.

### Operation descriptor SPI boundary (implemented foundation)

`ToolOperationDescriptor` is an extension-contributed, deployment-level description of a connector operation. It records connector type, stable operation ID, exact descriptor version, input/output JSON Schema documents, access classification, required scopes, idempotency, side-effect classification and source extension. `ToolOperationCatalog` rejects descriptors for connector types that are not registered and duplicate `(connectorType, operationId, version)` identities. Descriptor maps are deeply immutable.

This is deliberately not an authorization mechanism: `requiredScopes` describes what an operation expects; it does not prove a connection has those scopes. The current `/api/v1/catalog/tools` endpoint remains a connector-type authoring catalog and does not expose this operation catalog. Do not use deployment-level descriptors as a connection-specific allow-list.

## 9. Acceptance criteria for the next implementation increments

1. A connector connection can be created/tested without exposing credential values.
2. Discovery returns stable, versioned operations and input/output schemas for that connection's granted scopes.
3. Catalog results are filtered by tenant, project, enabled extension, connection and runtime compatibility.
4. Skill search can recommend required operations, but selecting a skill never silently grants them.
5. Agent binding validation rejects missing operations, incompatible schemas, missing connection refs and unauthorized operations.
6. A release lock pins skills, connector operations, extension artifacts and transitive runtime dependencies by digest.
7. A generated runtime contains only the selected connector implementation closure and runs without Studio/marketplace.
8. Credentials are injected at deployment/runtime and can be rotated/revoked without rebuilding the artifact.
9. Tests prove that an unselected operation cannot be called, a stale operation version fails closed, and a connector/secret outage produces a typed failure.


#### Trusted project context propagation

The reference run engine now captures each published agent definition's `studio.projectId` while loading the tenant's stored agent registry. The direct LLM path receives that project id only when the agent was resolved by stored registry id; inline workflow agent maps do not inherit project ownership. The approved-action connector resolves the declaring agent id from the stored approval declaration and looks up its project id in the same trusted per-run map. It ignores `wayang.project` supplied in workflow node configuration. A bound action without a stored project mapping fails closed.

This closes the project-context spoofing gap for the reference engine's two call paths. It does **not** itself wire the REST host's live authorizer or implement operation policy; bound/OAuth execution remains blocked until that adapter is configured.


### Trusted actor context for agent tool authorization — 2026-12-20

- The reference run engine passes the authenticated `userId` through immutable per-run host context to both direct and approved-action tool paths.
- Direct agent calls receive the actor as an internal `wayang.actor` field, outside model-visible workflow variables.
- Approved-action execution uses the host-supplied actor captured by the per-run connector composition; workflow variables, node configuration and pending-call data cannot override it.
- Missing actor identity fails closed.
- `AgentToolInvocationAuthorizer.Request` now carries the actor id so the REST authorization adapter can resolve current permissions for the actual caller.
- This is identity propagation, not the policy implementation itself; live role/project permission checks remain a separate required layer.


### REST live invocation authorization — 2026-12-20

- The REST host resolves the exact `(connectorType, operationId, version)` descriptor for every bound tool call.
- It re-resolves the tenant/project connection alias on every invocation, then checks current connected status, exact tenant/project/reference ownership, OAuth provider compatibility and all operation-required scopes.
- A host-provided `AgentToolOperationPolicy` must authorize the actor and operation. If no unambiguous policy provider is installed, the REST host denies the invocation; descriptor access and OAuth scopes are never treated as grants.
- The `humanApproved` request flag identifies the approved-action path only. It is not proof of consent and must not be accepted as a permission grant; policies requiring separate approval evidence must verify it independently.
- Only the authorized connection id/provider are returned. The existing invoker resolves the token afterward from the secret resolver.
- The authorizer is wired into both direct LLM calls and approved-action calls for the reference engine. Remote Gamelan workers still require an equivalent worker-side authorization integration; no Gamelan source is changed.


Remaining operation-lock gap: `ToolOperationDescriptor` is still metadata, not an executable dispatch binding. The authorizer proves the requested descriptor exists and is authorized, but the generic connector call must still be tied to that exact operation id/version so authored connector config cannot select a different operation. Do not call exact operation locking production-complete until that dispatch binding is implemented and tested.


### Version-pinned connector dispatch — 2026-12-20

- Bound tools now require `ServiceHandler.OperationConnector`, which declares an immutable supported set of exact `OperationKey(operationId, operationVersion)` identities.
- Direct LLM calls and approved actions verify the exact pair is supported and call `callOperation(id, version, config, arguments)`. Generic `Connector.call(config, arguments)` is never used for a bound tool; unsupported connectors/versions fail closed.
- Binding metadata and top-level `operation`, `operationId`, and `operationVersion` selector keys are removed from connector config. The immutable operation identity is supplied separately.
- Connector implementers must dispatch only the supplied identity and must not re-select an operation from config or arguments. The operation-aware SPI is a contract boundary; third-party connector implementations still require conformance tests and review.


## 10. Engine-neutral tool interoperability and the real runtime boundary

The connector-backed SPI is an interoperability contract, not a second agent runtime. Its purpose is
to let the same logical operation be consumed by Agent Builder, EIP, BPMN or another host without
requiring the connector implementation to inherit from Camel.

The current code has two relevant layers:

- The existing reference model loop is `LlmAgentInvoker` in `wayang-embed`. It owns model protocol calls, tool-call parsing, tool result feedback, per-run tool limits, output truncation/redaction and the existing `ServiceHandler.Connector` compatibility path. Bound legacy tools are guarded by the existing `AgentToolInvocationAuthorizer`.
- The newer engine-neutral `AgentToolProvider` / `AgentToolRegistry` contract and REST `ConnectorBackedAgentToolProvider` adapt registered connector operations into agent-callable descriptors and direct connector-registry invocations. `RestAgentToolSpiAuthorizer` adapts the host's existing live connection/policy/approval authorizer and passes safe authorization metadata to the provider.

**These layers are not yet one end-to-end production path.** Do not claim that an agent invocation uses
the SPI provider merely because its descriptor is visible or the provider is registered. The remaining
integration is an adapter at the existing `AgentInvoker` tool-dispatch boundary:

1. Resolve the model's tool name against the immutable AgentSpec tool allow-list and a version-pinned descriptor.
2. Construct the SPI invocation only from trusted run context (tenant, project, agent, actor, run, deadline,
   correlation and immutable binding); the model contributes arguments only.
3. Authorize once through the host's live operation, connection, scope, actor-policy and approval checks.
   Pass the resulting safe authorization metadata to the provider; do not call the legacy authorizer again.
4. Dispatch the provider result back into the existing model loop with the existing size bounds,
   redaction, audit, cancellation and deadline semantics.
5. Preserve the legacy connector path for unbound/native tools until compatibility and parity tests pass.
   Migrate deliberately; do not create a second model loop or silently change legacy tool semantics.

Camel is optional in this lifecycle. A Camel-backed connector provider may execute an operation through
the Camel adapter, but Agent Builder calls the provider contract directly; it must not create a Camel
route per tool call or make Camel a dependency of the agent model loop. Non-Camel connector providers
and native tools are equally valid.

The next runtime-integration milestone is incomplete until tests execute both native and connector-backed
tools through the real `LlmAgentInvoker` / `AgentInvoker` path, including trusted context provenance,
tenant/project isolation, operation-version pinning, denied and replayed approval, expired deadlines,
provider failure/cleanup, cancellation, output redaction/bounds and compatibility with existing
`ServiceHandler.Connector` tools.


## 11. Reference model-loop dispatch adapter

The reference `LlmAgentInvoker` accepts an optional `AgentToolRegistry` plus the existing
`AgentToolInvocationFactory`. For an explicitly bound tool, it resolves the immutable connector
operation tool ID and, when that exact provider descriptor is installed, dispatches through the SPI
registry before considering the legacy `ServiceHandler.Connector` path. The registry performs the
single SPI authorization handoff; the legacy authorizer is not called again for that invocation.
Unmatched bindings continue through the legacy path for compatibility.

The adapter verifies that the provider descriptor is connector-backed and matches the exact bound
operation ID and version. A provider descriptor marked approval-required fails closed until the
host supplies a verified approval flow. SPI calls require trusted tenant, stored-project, actor and
workflow-run identity. `AgentHandler` supplies the engine run ID, and `SubAgents` propagates the
immutable context through nested agent frames. The model contributes only the argument payload.

The reference server can compose the optional registry/factory through the overloaded
`AgentRuntimes.select(..., authorizer, registry, invocationFactory)`. The host still owns provider
discovery, connector type-to-ID mapping, secret-aware connector configuration, operation policy,
schema validation and result sanitization. This wiring point does not imply that every REST
deployment has enabled or configured a registry.

The synchronous model loop waits only until the remaining agent deadline, requests best-effort
cancellation on timeout/interruption, enforces a 1 MiB provider-result envelope limit and preserves
the existing model-facing untrusted-result wrapper and character bound. Provider implementations
remain responsible for closing connector instances and ensuring secret values are not emitted in
their result payloads. End-to-end cancellation semantics depend on provider support and require
provider conformance tests.


## 12. Exact operation-version enforcement at the connector boundary

Agent Builder operation-version pinning must not stop at the model-loop adapter. The SPI connector
contract carries `operationVersion` on each `ConnectorInvocation`, and each
`ConnectorOperationDescriptor` declares its own version. The registry rejects a matching
operation ID with a different version. The REST Agent Builder provider also checks that its
published host operation metadata exactly matches the installed connector's operation version,
idempotency and mutation metadata before exposing the tool.

The legacy constructor overloads represent version `1.0.0` for source compatibility. New connector
providers should declare operation versions explicitly. Connector operation version changes are
contract changes and must be reflected in the provider manifest and publisher dependency lock.
