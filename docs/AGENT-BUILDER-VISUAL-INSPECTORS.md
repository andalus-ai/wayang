# Agent Blueprint: typed inspectors

## Purpose

The Visual Agent Blueprint may expose editable fields only when Wayang already has a documented canonical definition contract. Connector catalog labels, categories and descriptions are discovery metadata; they are **not** configuration schemas.

The inspector must not infer fields from connector names, expose credentials as ordinary text, or imply that configuration establishes a connection, grants permissions, or proves runtime readiness.

## Current supported Visual inspectors

### Legacy model identifier

The Model block exposes the existing top-level `model` string as an opaque legacy identifier. Visual mode can edit or clear that exact field; it does not infer a provider, split composite identity, or write a speculative `modelSelection` object.

The Andalus model catalog client exists in Studio, and the authenticated `GET /api/v1/models` endpoint is available only when explicitly enabled with deployment visibility. That endpoint is deployment-scoped rather than tenant-scoped and must not be enabled where it could expose private provider metadata across tenants. The separate persisted agent-selection/invocation contract is still required before a catalog picker can safely commit a provider/model pair. Catalog metadata, registration, reachability, runtime readiness, and runnability remain distinct.

### Agent identity and behavior

The selected central Agent block edits the same canonical fields as Basic mode:

| Field | Definition path | Behavior |
| --- | --- | --- |
| Agent name | `name` | Optional string |
| Role, tone, reply language | `options.persona.role`, `.tone`, `.language` | Optional strings |
| Boundaries | `options.persona.boundaries` | Optional list of non-empty strings, edited one per line |
| System prompt | `systemPrompt` | Optional string; template placeholders remain literal |
| Input template | `inputTemplate` | Optional string; runtime default applies when empty |

The inspector patches only these fields and preserves unknown document, `options`, and `persona` keys. Catalog-backed provider/model selection, output guardrails, tools, and skills remain separate concerns.

### Output guardrails

The Guardrails block edits the existing options.guardrails contract:

| Field | Definition path | Accepted values |
| --- | --- | --- |
| Maximum output characters | options.guardrails.maxOutputChars | Optional integer from 1 through 100000 |
| Redaction | options.guardrails.redact | Any subset of email, phone, card |
| Blocked terms | options.guardrails.blockedTerms | Up to 50 non-empty terms, each at most 100 characters |

An empty value removes the corresponding supported field; when all three controls are empty, the guardrails object is removed if no other extension fields remain. Unrecognized fields are preserved rather than silently discarded. The inspector preserves unrelated document and options fields and rejects malformed containers rather than replacing them.

These controls apply to text returned by the agent, not prompts or tool calls. A matching blocked term withholds the returned text value; redaction is pattern-based and best effort, not a privacy guarantee. Tool approval and access control remain separate controls.

### Tool approval gates

Approval is represented by the agent-level `requireApproval` list of tool names, not by a `needsApproval` property on each tool object. The Visual Blueprint reads and writes that canonical list. A legacy per-tool `needsApproval: true` value is recognized for migration and removed when the tool is next edited.

The Basic Agent Builder already reads and writes this same root-level list. The Visual inspector also migrates a legacy per-tool `needsApproval: true` flag when that tool is next edited. The current Wayang embedded LLM runtime refuses an approval-gated tool call and tells the model it cannot run it. It does **not** suspend the run, create a pending approval request, or resume after a human decision. The Andalus adapter carries `requireApproval` as agent-definition constraint data, but Andalus does not currently enforce that constraint. Therefore this switch is an execution gate only in the Wayang embedded runtime, not a complete human-in-the-loop approval workflow or a portable enforcement guarantee. A resumable approval experience needs a separate durable request/decision lifecycle and must be designed with the runtime/workflow boundary.

### Runtime limits

The Execution limits block edits the existing optional top-level fields:

| Field | Definition path | Accepted values |
| --- | --- | --- |
| Maximum steps | `maxSteps` | Integer from 1 through 50 |
| Timeout | `timeoutSeconds` | Integer from 1 through 3600 |

Both fields are optional. An empty value removes that field so the runtime default applies. The inspector validates the same bounds as Basic mode and preserves unrelated definition keys. The block remains visible when both values are absent, making the defaults and edit affordance discoverable. These are agent execution limits, not workflow-engine scheduling or timeout controls.

## Current supported connector inspectors

### `rag-search`

The first typed connector inspector reuses the guided configuration contract already present in the Basic Agent Builder:

| Field | Definition path | Behavior |
| --- | --- | --- |
| Knowledge base | `config.knowledge` | Optional string; empty removes the key |
| Retrieval method | `config.retrieval.method` | `bm25`, `vector`, or `hybrid` |
| Maximum passages | `config.retrieval.topK` | Integer from 1 through 50; default display is 5 |

Vector and hybrid retrieval require an embedder configured when documents are ingested. The server remains authoritative for validating the knowledge base and runtime compatibility.

Edits copy the existing config and nested retrieval map, then update only the selected field. Unknown top-level config and retrieval keys must survive. The UI does not upload or ingest documents.

## Other connector types still deferred

- **MCP:** Visual mode now reuses the Basic editor's documented fields: endpoint URL, saved Wayang server shortcut, operation, imported remote tool selection, optional imported input schema (`config.parameters`), and `failOnToolError`. The saved-server and imported-tool data are metadata for authoring only; they do not establish connectivity, authorization or runtime readiness. Manual endpoint and tool-name entry remain available when metadata is absent. Credentials remain opaque `${secret:NAME}` references and are never loaded into the inspector.
- **Other connector types:** remain metadata-only in Visual mode until a typed schema/editor contract exists.
- **Advanced JSON:** remains available in Basic/Pro. Do not add a generic JSON editor to the Visual inspector as a substitute for schema-backed controls.

## Extension requirements

A future typed inspector should:

1. Be based on a versioned connector configuration schema or an existing authoritative typed editor contract. MCP specifically reuses the Basic editor's `McpServerChoice` / `McpToolChoice` metadata contract.
2. Be a focused component in its own file; do not grow the canvas, screen or shared inspector into a god file.
3. Update only fields it owns and preserve unknown top-level and nested config keys.
4. Validate locally for usability while leaving server validation authoritative.
5. Treat secret references as references; never reveal or copy resolved credentials. The MCP inspector may copy imported JSON Schema metadata into `config.parameters`, but must not copy credentials or imply that MCP annotations enforce authorization.
6. Avoid implying connectivity, authorization, installation or runtime readiness.
7. Include tests for defaults, invalid values, unknown-field preservation, malformed entries and schema evolution.
8. Keep Basic, Visual and Pro editing the same canonical agent definition; no mode-specific serialized format.

The Blueprint remains a spatial authoring view, not an execution DAG. Durable sequencing remains a workflow-engine responsibility.

The durable approval architecture and current cross-repository implementation findings are documented in [Agent Builder: durable human-in-the-loop contract](AGENT-BUILDER-DURABLE-HITL.md). Until that lifecycle is integrated, do not label `requireApproval` as a human-review workflow or imply that a tool call can resume after a reviewer decision.
