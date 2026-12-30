# Wayang

A unified, extensible **multi-mode low-code platform** for Agent Builder, Integration / ESB, Business Automation (BPMN / DMN), and Intelligent Business Automation, with Creative Content as a future mode. Built on top of **Andalus** (agent runtime) and **Gamelan** (durable workflow engine).

**Product architecture:** [Multi-Mode Platform Architecture](docs/MULTI-MODE-ARCHITECTURE.md) defines the mode boundaries, neutral core, capability packs, specialized designers, engine adapters, two-phase lifecycle, and Community / Pro / Enterprise deployment direction.

Wayang owns definitions and the user-facing model. Apache Camel is the selected integration execution engine; Gamelan remains the durable business-workflow engine. The existing in-memory EIP executor is retained temporarily for compatibility while routes migrate to Camel.

**Architecture and developer guide with diagrams:** [`docs/guide/`](docs/guide/README.md).

**Maven artifact distribution:** [`docs/MAVEN-PUBLISHING.md`](docs/MAVEN-PUBLISHING.md) (GitHub Packages and Maven Central).

**Error contract and handling architecture:** [`docs/ERROR-MANAGEMENT.md`](docs/ERROR-MANAGEMENT.md) (planned WEM contract; current API compatibility is documented in [`docs/API.md`](docs/API.md)).

**Two ways to run it** (details and status in [`docs/EDITIONS.md`](docs/EDITIONS.md)): *Community/development*, one all-in-one runtime that is Studio, design server and execution together; and *Pro/Enterprise*, a production Studio kept separate from **generated runtimes** (an agent service, or a BPMN/DMN/workflow service) and managed by **Wayang Console** (separate repository). Definitions are the same in both.

| Concern | Owned by |
|---|---|
| Process / decision / integration / agent *definitions*, validation, compilation | **Wayang** (this repo) |
| Durable workflow execution (scheduling, retries, persistence, run history) | **Gamelan** |
| Agent execution (models, tools, memory, guardrails) | **Andalus** |

## Modules

| Module | What it is | External deps |
|---|---|---|
| `wayang-expression` | Bounded FEEL-style expression language shared by everything below | none |
| `wayang-cel` | Additive, engine-neutral CEL contracts and deterministic typed test primitives; does not replace FEEL (see `docs/CEL.md`) | JDK only |
| `wayang-rag` | Knowledge foundation for RAG agents: text extraction from txt/md/html/json/csv/docx/xlsx/pptx, selectable chunkers (fixed, paragraph, heading, clause, parent-child) and retrieval (BM25, vector, hybrid RRF, optional MMR and parent expansion) over a bounded knowledge base (see `docs/RAG.md`) | JDK only |
| `wayang-endpoints` | Optional extension (ENDPOINTS feature): ESB-style endpoints; file system steps (`fs-read/write/list/move/delete`, `fs` trigger source; confined to `WAYANG_ENDPOINTS_FS_ROOT` per tenant) and SQL (`sql`, `jdbc` trigger source; only databases in `WAYANG_ENDPOINTS_JDBC_URLS`) (see `docs/ENDPOINTS.md`) | JDK only |
| `wayang-knowledge` | Optional extension (KNOWLEDGE feature): `rag-ingest`, `rag-search`, `rag-forget`, `rag-list` and file storage steps (`file-put/fetch/get/list/delete/purge`, retention) over `wayang-rag`, usable as workflow nodes or agent tools; per-tenant named knowledge bases, persisted when a storage directory is set (see `docs/RAG.md`) | JDK only |
| `wayang-dmn` | Decision tables (UNIQUE/FIRST/ANY/COLLECT/RULE ORDER, aggregators), decision graphs with inferred dependencies, Map loader | none |
| `wayang-business-process` | BPMN subset (events, XOR/AND/OR gateways, service/rule/agent/EIP/user tasks, timers, message waits): model, validation, compiler to an acyclic plan, dead-path-elimination runtime, BPMN 2.0 XML import/export (supported subset; unsupported elements are rejected, not ignored) | none |
| `wayang-integration-spi` | Engine-neutral integration runtime contracts (published artifact envelope, runtime/provider SPI, deployment lifecycle and capability descriptor); no Camel types leak into the domain boundary | JDK only |
| `wayang-integration` | Existing EIP + mapper retained during Camel migration:  declarative mapper, JSON/CSV/XML conversion, filter, splitter, router/choice, recipient list, multicast/scatter-gather, dead-letter guard, call (enrich/wire tap), aggregator, resequencer, idempotent receiver, validator, claim check, loop, routing slip, switch/normalizer, load balancer, retry, circuit breaker, throttler, delayer, batch, lookup, durable aggregator, delivery guarantees, parallel multicast, Studio step builder (see `docs/INTEGRATION.md` and `docs/EIP.md`) | none |
| `wayang-agent` | Declarative agent specs (YAML/Map), `AgentTemplate` agent factory (`${param}` -> concrete specs), prompt templates, `AgentInvoker` port | snakeyaml |
| `wayang-runtime` | `NodeRunner`, domain handlers, wait registry, in-memory **reference engine** | the modules above |
| `wayang-connectors` | Real outbound connectors for service tasks: `http` (methods, headers, query, JSON body, timeouts, size cap, no redirects, retryable vs permanent failures by status) behind an SSRF guard. **Tested against a real local HTTP server and end to end through a process with a `${secret:}` header** | JDK only |
| `wayang-store-jdbc` | Durable `WaitRegistry` and `DefinitionStore` over plain JDBC + schemas. **Contract-tested on PostgreSQL 16** | JDK `java.sql` only |
| `wayang-deployment` | Engine-neutral deployment lifecycle ledger, JDBC persistence, trusted target SPI, audited activation/rollback/deactivation, and durable idempotency receipts with crash-recovery states (`docs/deployment/`) | JDK `java.sql`; H2 tests |
| `wayang-api-core` | Transport-neutral API: tenant-scoped definition store (draft CAS + immutable versions), publish-time validation, run/task/message/timer operations, RBAC, event bus, WebSocket session protocol, in-memory reference engine. **Tested (15 tests)** | runtime |
| `wayang-api-rest` | Quarkus shell: REST resources, WebSocket `/ws/events`, gRPC service + `.proto`, OIDC/JWT principal, timer ticker. **Not compiled against real Quarkus/gRPC; see docs/API.md** | Quarkus |
| `wayang-gamelan-worker` | Plan -> Gamelan `WorkflowDefinition`; six `@Executor`s; wait parking; deploy facade; **`GamelanReleaseEngine`** (durable runs for generated releases) | Gamelan, Mutiny, CDI |
| `wayang-adapter-gamelan` | **`GamelanRunEngine`** (API run engine on Gamelan, tenant-qualified definitions) | Gamelan, Mutiny, CDI |
| `wayang-adapter-andalus` | `AgentInvoker` over Andalus `ExecutionService`; `NodeProvider` publishing Wayang nodes to the Andalus catalog | Andalus |
| `wayang-mcp` + connector `mcp` | See `docs/MCP.md`: call MCP tools from workflows (input/output mappers); generate an MCP server from Swagger/OpenAPI | - |
| `wayang-connectors` (Telegram, Slack, WhatsApp, Gmail, SMTP, IMAP, Discord, Teams, GitHub, Notion, Google Calendar and Sheets, Twilio, Resend, Airtable, Todoist, Linear, Trello, SOAP/WSDL, GraphQL, A2A, gRPC (Connect), WebSocket, scripting (CES, JavaScript, Python via JSR-223), RSS poller, GitHub webhook) + triggers | See `docs/TRIGGERS.md`: webhook and polling triggers, Telegram send/receive; Gmail via OAuth2 in `docs/EMAIL.md`; any other mail server and Discord in `docs/MAIL.md`; GraphQL, A2A, gRPC, WebSocket in `docs/PROTOCOLS.md`; scripting in `docs/SCRIPTING.md` | - |
| Workspace bundles, configuration, vault | Export/import a project as a bundle (dry run first, no secret values), `${config:NAME}` settings per tenant/project, master keys from a file or HashiCorp Vault, `${secret:vault.NAME}`, encrypted secrets archive: `docs/WORKSPACE.md` | - |
| Release (design phase to production) | Publish a project's *published* versions as a generated Maven project that runs without the server: standalone CLI, HTTP service, or a Quarkus service with durable runs on Gamelan, only the dependencies the workflows use, Dockerfile and Kubernetes manifest: `docs/RELEASE.md` | `wayang-embed`, `wayang-publish` |
| Profiles and extensions | `WAYANG_PROFILE` (full, automation, integration, agentic, custom) limits what a runtime serves; `WayangExtension` (ServiceLoader) adds connectors, pollers, webhook providers and custom executor handlers: `docs/PROFILES.md` | `wayang-runtime` |
| `wayang-adapter-numu` | Identity/tenancy/authz through Numu `AuthCheckService`: PAT/JWT resolution, tenant scoping, permission mapping (`docs/IDENTITY.md`) | Numu |
| `studio` | One Flutter app (Riverpod): process/decision designers, agents & pipelines editor, runs, task inbox, projects, secrets. Consolidates the former Studio and the single-instance operations screens (runs, task inbox, secrets); the fleet-management Console is a separate repository | Wayang API |
| `wayang-examples` | Loan approval: DMN + XOR + human review + agent + EIP splitter | - |

Try it without any infrastructure: run `tech.kayys.wayang.examples.LoanApproval`.

## How BPMN runs on a dependency-only scheduler

Gamelan starts a node when all `dependsOn` nodes are COMPLETED and does not evaluate branch
conditions. Wayang therefore compiles every process to a DAG and uses **dead-path elimination**:
every node is scheduled; a node on a path that was not taken completes immediately and marks its
outgoing flows dead (`<node>.flow.<flowId> = false`). Gateways decide which outgoing flows are live.
See `docs/ARCHITECTURE.md`.

## Design rules

- Existing expressions are bounded and deterministic: no reflection, I/O, regex, randomness; limits on source
  length, nesting and evaluation steps. Missing data yields `null` (FEEL semantics) unless strict.
- CEL is an additive, opt-in language integration; it does not change existing FEEL expression semantics.
- Invalid definitions fail at **deploy time** (every expression, rule and pipeline is parsed up front).
- Cycles are rejected, with guidance (model repetition with an EIP splitter or retry policy).
- Delivery guarantees are explicit; `EFFECTIVELY_ONCE` requires an idempotent step.

## Status and honest limitations

Read `docs/ARCHITECTURE.md` section "Verification status" before relying on this. What happened to the modules imported from `Backend/wayang` is in `docs/CONSOLIDATION.md`; unported ones live in `attic/` and are not part of the build.
In short: the pure modules are unit-tested; the Gamelan integration was checked against Gamelan's real
`WorkflowRun` scheduler; **nothing has been run against a live Gamelan or Andalus deployment**, and
the Maven build has not been executed.

## Build

```
mvn -q verify
```
(Requires JDK 21+. Gamelan 0.1.1 and Andalus 0.0.1 artifacts must be resolvable.)


## Shared contracts

The shared, versioned contracts for Wayang and the standalone Wayang Console are being established in [Wayang Core](https://github.com/andalus-ai/wayang-core). Workflow semantics, compilation, runtime execution and local plugin lifecycle remain in this repository; Console fleet management and central plugin governance remain in [wayang-console](https://github.com/andalus-ai/wayang-console). See [the shared Core boundary](docs/SHARED-CORE.md). Existing contracts remain authoritative until the documented compatibility-preserving migration is completed.
