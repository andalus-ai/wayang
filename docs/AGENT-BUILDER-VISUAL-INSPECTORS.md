# Agent Blueprint: typed connector inspectors

## Purpose

The Visual Agent Blueprint may expose connector settings only when Wayang already has a documented, typed authoring contract for that connector. The connector catalog's label, category and description are discovery metadata; they are **not** a configuration schema.

The inspector must not infer fields from connector names, expose credentials as ordinary text, or imply that configuration establishes a connection, grants permissions, or proves runtime readiness.

## Current supported Visual inspectors

### Agent identity and behavior

The selected central Agent block edits the same canonical fields as Basic mode:

| Field | Definition path | Behavior |
| --- | --- | --- |
| Agent name | `name` | Optional string |
| Role, tone, reply language | `options.persona.role`, `.tone`, `.language` | Optional strings |
| Boundaries | `options.persona.boundaries` | Optional list of non-empty strings, edited one per line |
| System prompt | `systemPrompt` | Optional string; template placeholders remain literal |
| Input template | `inputTemplate` | Optional string; runtime default applies when empty |

The inspector patches only these fields and preserves unknown document, `options`, and `persona` keys. Model selection, guardrails, tools, skills, and runtime settings remain separate concerns.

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

## Deferred connector types

- **MCP:** Basic mode has a richer guided editor for endpoint URL, operation, remote tool selection, parameters and error behavior. Visual mode does not expose it yet. It needs a dedicated design for secret references, imported input schemas and saved-server metadata before it is safe to reuse.
- **Other connector types:** remain metadata-only in Visual mode until a typed schema/editor contract exists.
- **Advanced JSON:** remains available in Basic/Pro. Do not add a generic JSON editor to the Visual inspector as a substitute for schema-backed controls.

## Extension requirements

A future typed inspector should:

1. Be based on a versioned connector configuration schema or an existing authoritative typed editor contract.
2. Be a focused component in its own file; do not grow the canvas, screen or shared inspector into a god file.
3. Update only fields it owns and preserve unknown top-level and nested config keys.
4. Validate locally for usability while leaving server validation authoritative.
5. Treat secret references as references; never reveal or copy resolved credentials.
6. Avoid implying connectivity, authorization, installation or runtime readiness.
7. Include tests for defaults, invalid values, unknown-field preservation, malformed entries and schema evolution.
8. Keep Basic, Visual and Pro editing the same canonical agent definition; no mode-specific serialized format.

The Blueprint remains a spatial authoring view, not an execution DAG. Durable sequencing remains a workflow-engine responsibility.
