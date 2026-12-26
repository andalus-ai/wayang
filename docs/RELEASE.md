# From design to release

> Architecture navigation: see the [Wayang Architecture Documentation Map](architecture/README.md) for the authoritative Studio lifecycle, plugin composition, module ownership, release-resolution and implementation-audit documents.

Wayang is a low-code application generator with two distinct phases.

1. **Studio authoring/design:** the integrated authoring environment provides the complete supported design-time capability catalog across its Studio realms: editors, schemas, validators, palettes, connector catalogs, preview/test tools, templates and compiler/release tooling. It can be packaged as one monolithic Studio application. This is intentionally a superset of any one project's eventual runtime dependencies.
2. **Publish/compile/release:** selected immutable published versions are compiled into an application artifact with only the required runtime dependency closure. The generated application runs without Studio. Current release targets documented below include `STANDALONE`, `SERVICE` and `GAMELAN`; a fully decomposed multi-service topology and Console-managed deployment are broader platform targets and must not be inferred from the existence of one HTTP service.

The full Studio distribution is not copied into the generated application. The compiler carries only the selected domain packs, components, connectors, engine adapters and workers needed by the design, plus configuration schemas and secret references (never secret values).

Wayang still does not grow a second workflow engine: a release embeds the same node runner and reference engine used in design.

## What goes in, what comes out

`POST /api/v1/projects/{id}/release/plan` says what a release would contain; `POST /api/v1/projects/{id}/release` downloads it as a
zip (a Maven project). Body (all optional): `target` (`SERVICE` default | `STANDALONE` | `GAMELAN`), `engine` (`EMBEDDED` default for GAMELAN | `REMOTE`), `gamelanVersion`/`quarkusVersion` (GAMELAN only), `groupId`, `artifactId` (default from the
project name), `version`, `package`, `port`, `profile`. The plan also returns the exact component IDs selected by the profile. All options are validated. Needs the same permission as
exporting the project. Studio's Workspace release center previews the plan, downloads the generated ZIP directly through the authenticated API, and offers a token-safe shell command for automation. The direct download displays the release ID, SHA-256 digest and any returned signature/key ID. Downloading does not deploy or activate the application.

The input is the project's workspace bundle (see `docs/WORKSPACE.md`) built in *release mode*:

* **no editor metadata**. A definition's `studio` block (layout, tags, project id) is dropped from every definition in a release; a plain workspace export keeps the layout and tags but not the project id.
* **published versions only**. A draft is never used; a definition that was never published stops the release and is named. If a
  newer draft exists it is reported in the bundle's notes, and the published version is what ships.
* **enabled triggers only** (switched-off ones are dropped, no design-time secret hashes), **no secret values** (only `${secret:NAME}` references), **only the settings the definitions refer to**
  (tenant-wide settings nothing uses are left out), nothing that ties it to this server (no project id).

The publisher resolves each process element to a stable component ID and expands the exact dependency closure from the profile-filtered registry. The component lock is dependency-first, sorted and SHA-256 digested; the digest and component IDs are repeated in release metadata. A project dependency graph additionally attributes direct component roots to each published definition and records the resolved component edges; its digest is included in release metadata and it is bound to the component lock digest. This is a component contract graph, not yet a full Maven artifact/JAR closure.

The release server also resolves a **trusted provenance inventory** before invoking the publisher. Built-in BPMN element types map to the versioned `wayang-bpmn` capability pack and node descriptors; extension-typed documents can reference trusted node `typeId` values in their `nodes` or `elements` collections. Trusted definition descriptors may declare engine IDs, which must resolve to exactly one installed engine adapter. Adapter runtime-component requirements are passed into the existing component resolver, then flow into the component lock, dependency graph and artifact lock. Missing exact pack versions, node descriptors or declared engine adapters fail release generation rather than being guessed.

Release provenance is recalculated from the design server's registries; bundle-supplied provenance is not authority. The generated release records exact pack, node-descriptor and engine-adapter versions but omits source tenant/project identifiers. See [Release Provenance Resolution](architecture/RELEASE-PROVENANCE-RESOLUTION.md) for the trust boundary and current supported mapping shape.

The output is deterministic: the same bundle and options give a byte-identical zip (sorted entries, fixed timestamps), so a release
can be compared and reproduced.

```
pom.xml                              only wayang-embed (+ wayang-connectors when a workflow calls a connector)
src/main/java/<pkg>/App.java         generated: builds the runtime, wires only the connectors the workflows call
src/main/java/<pkg>/Processes.java   generated: process ids as constants, published versions, connectors used
src/main/java/<pkg>/Agents.java      only when a workflow has agent tasks: an explicit stub to implement
src/main/resources/wayang/bundle.json   the workflows; do not edit, release again instead
src/main/resources/wayang/component-lock.json  exact component IDs, versions, dependency closure and profile
src/main/resources/wayang/release.json  target, bundle hash, processes, components, connectors and component-lock digest
Dockerfile, .dockerignore, .gitignore, .env.example, README.md
deploy/kubernetes.yaml               SERVICE and GAMELAN (not STANDALONE): Secret, Deployment, Service (GAMELAN with the embedded engine adds the data volume claim). The pod: non-root,
                                     seccomp RuntimeDefault, all capabilities dropped, read-only root filesystem, no service-account token, startup/readiness/liveness
                                     probes, a 5 s preStop sleep and a 40 s grace period that fit the drain, resource requests and a memory limit
```

## Running a release

```
mvn -q package
java -jar target/app.jar check               # lists missing secrets; exit 1 if any
java -jar target/app.jar run <process> --input in.json [--wait-seconds N]   # exit 0 completed, 1 failed, 2 waiting
java -jar target/app.jar serve               # SERVICE: HTTP on WAYANG_PORT
```

Secrets come from the environment, never from the bundle: a file `$WAYANG_SECRETS_DIR/NAME` (Docker/Kubernetes secrets) or the
variable `WAYANG_SECRET_<NAME>` (upper case, `.` and `-` become `_`). Settings: `WAYANG_CONFIG_<NAME>`, else the value the bundle
carried. Vault, cloud (`aws.`, `gcp.`, `azure.`) and `file.` secret names are not supported in a release: generation refuses them.
`WAYANG_REQUIRE_SECRETS=true` refuses to start while one is missing. Connectors keep their SSRF guard:
`WAYANG_CONNECTORS_ALLOWED_HOSTS`, `WAYANG_CONNECTORS_ALLOW_PRIVATE`.

### The HTTP service

```
GET|POST /approve                      a signed approval link from an email (GET shows a confirm page, POST answers once); no API key, the signature is the credential (docs/TRIGGERS.md)
GET  /healthz   GET /readyz            probes, no auth (readyz: 503 while a required secret is missing; counts only)
GET  /v1/openapi.json                  the OpenAPI 3.0 description of this release (needs the API key): its own process and agent ids as enums, file and webhook routes only if it serves them; a test fails when a documented route stops existing
GET  /v1/release                       project, processes + versions, agents, bundle hash, missing secret names, and the release identity (target, Wayang version, components, connectors, component/artifact lock digests) for an inventory such as the Console's
POST /v1/processes/{id}/runs           {"input": {...}}  -> 201 with the run (maybe WAITING with a task token)
GET  /v1/runs[?processId=&limit=]      GET /v1/runs/{id}      POST /v1/runs/{id}/cancel
POST /v1/tasks/{token}/complete        {"outputs": {...}}
```

Everything under `/v1` needs `Authorization: Bearer <WAYANG_API_KEY>` (or `WAYANG_API_KEY_FILE`), compared in constant time.
Without a key it starts only on loopback. Bodies are capped (1 MB), must be JSON objects, and errors never carry a stack trace.

### Operating the service

* **Request ids.** Every response carries `X-Request-Id` (the caller's, if it is 1-64 letters, digits, `.`, `_`, `-`; otherwise a generated one). Pass the same id from your gateway to correlate.
* **Logs.** One JSON line per request on stderr: `ts, level, msg, requestId, method, path, status, durationMs`. Never the query string, headers, body, API key or an exception message (those can carry secrets). The path hides what is a capability: `/v1/tasks/{token}/complete` and `/hooks/{hook}` are logged as templates, never with the task token or the webhook name. An unexpected error logs `internal-error` with the exception class and request id, and the caller gets `500 Internal error`. Probes and `/metrics` are not logged. `WAYANG_ACCESS_LOG=off` silences all of it.
* **Metrics.** `GET /metrics` (Prometheus text format; needs the API key like `/v1`, so scrape it with a bearer token): `wayang_http_requests_total{route,method,code}`, `wayang_http_request_duration_seconds` (histogram), `wayang_http_in_flight_requests`, `wayang_http_queue_size`, `wayang_ready`, `wayang_draining`, `wayang_missing_secrets` (a count, never names), `wayang_uptime_seconds`, `jvm_memory_heap_used_bytes`, `jvm_threads_live`, `wayang_build_info`. Labels are bounded by construction: routes are a fixed set (`v1_runs`, `v1_agents`, ... `other`), never a path or id.
* **Graceful shutdown.** On SIGTERM `/readyz` turns 503 (`"draining": true`) while `/healthz` stays 200, new `/v1` and `/hooks` requests are refused with `503` and `Retry-After: 1` (a provider retries a webhook), and requests already running get `WAYANG_SHUTDOWN_GRACE_SECONDS` (default 20, at most 300) to finish before they are interrupted. The generated `deploy/kubernetes.yaml` matches this: `terminationGracePeriodSeconds: 40`, a 5-second `preStop` sleep (Kubernetes 1.30+) so the Service stops routing first, a `startupProbe`, `seccompProfile: RuntimeDefault` and all capabilities dropped.
* **Operating the embedded edition.** [RUNBOOK-STANDALONE.md](RUNBOOK-STANDALONE.md): what is state, start and stop, runs that were waiting, backup and restore, upgrade and rollback, what to watch, symptoms. Backup and restore are exercised in CI (`gamelan-release-e2e`); an upgrade between two different releases is not.
* **Audit.** `run.start`, `run.cancel`, `task.complete` and `agent.chat` each write one `audit` line (`action`, `requestId`, `processId`/`agentId`, `runId`, `traceId` when sent). Never inputs, outputs, task tokens, chat ids or the API key. A request that fails (404, 409) is not audited as the action.
* **Trace correlation.** A valid W3C `traceparent` header puts its trace id in the `traceId` field of the request and audit lines, so logs join the caller's trace. `traceparent` is not forwarded to connectors.
* **Trace export (off by default).** Set `OTEL_EXPORTER_OTLP_ENDPOINT` (or the full `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT`) and the release sends one server span per request, except `/healthz`, `/readyz` and `/metrics`, over OTLP/HTTP with JSON (`http/json`, the only protocol; the path `/v1/traces` is appended to the base endpoint). The span continues the caller's trace and parent span when a valid `traceparent` came in. A span holds the method, the route template (`/v1/runs/{id}`, never an id, token or query), the status code, the request id, and `service.name` (`OTEL_SERVICE_NAME`, default the release name) with the bundle digest as `service.version`; nothing else. `OTEL_EXPORTER_OTLP_HEADERS` (`name=value,...`, usually an auth token) is sent to the collector and never logged; credentials in the endpoint URL are refused. Spans queue in memory (at most 2048) and are sent in batches by a background thread, so a slow or dead collector never delays a request: overflow is dropped, and a failure produces at most one warning a minute. `OTEL_SDK_DISABLED=true` turns it off. **Sampling** follows the standard variables: `OTEL_TRACES_SAMPLER` is `always_on`, `always_off`, `traceidratio`, or any of them prefixed `parentbased_`; the default is `parentbased_always_on`. `OTEL_TRACES_SAMPLER_ARG` is the ratio (0 to 1) for `traceidratio`. A parent-based sampler follows the caller's `traceparent` sampled flag when one came in, so a caller that sends `-00` is no longer exported (before sampling existed every request was); a caller with `-01` and a request without a caller are still exported. `traceidratio` decides from the trace id, so every service using the same ratio keeps the same traces. Requests left out are counted, not queued. A bad value stops the start and names the variable, never its value. Not done: child spans for process nodes and connector calls, `http/protobuf` and gRPC, and metrics or logs over OTLP.
* **Rate limit.** `WAYANG_RATE_LIMIT_PER_MINUTE` (default 0 = off, at most 100000) caps authorised `/v1` requests (token bucket, bursts up to the limit but at most 600) and answers `429` with `Retry-After`. Bad keys, probes and `/metrics` are not counted.
* **Runs are in memory** in the SERVICE and STANDALONE targets: a restart loses runs that are waiting. `WAYANG_STATE_DIR` keeps poll cursors, schedule state, conversation memory and ratings, **not runs**. Durable runs are the GAMELAN target's job (Wayang does not build a second durable engine): use it when a run may wait for days.
* **Not done yet:** child spans and forwarding `traceparent` to connectors, per-caller rate limits (there is one API key, so one bucket), TLS in the service itself (terminate it at the ingress), and a tamper-evident audit store (audit lines go to stderr; ship them to your log pipeline).

## Limits you should know about

* **SERVICE/STANDALONE: runs live in memory** and are lost on restart; one replica only. For durable or long-running workflows use
  the `GAMELAN` target (below).
* **Agent tasks** run through the built-in model loop (below); `Agents.java` is the seam to swap in another runtime such as Andalus.
* **Triggers** (webhook and polling) run in `serve` only; see below. Chat channels beyond the poll sources and webhook providers listed there are not carried.
* **Dependency pruning is coarse**: `wayang-embed` depends on `wayang-runtime`, which carries the expression, DMN, BPMN, EIP and
  agent libraries; the one real choice is the connector library. No Quarkus, REST framework, store or Studio code is included.
* The generated project needs `tech.kayys.wayang:wayang-embed` (and `-connectors`) at `wayang.release.wayang-version` from a
  repository you control (`mvn install` in the Wayang repo, or your registry): they are not on Maven Central.

## Verified and not

Verified here with the plain-javac runner (no Maven): bundle parsing and refusal of unpublished definitions, the embedded runtime
(secrets/settings from the environment, parking on tasks, cancel, listing), the HTTP service (auth, limits, errors, loopback rule), the
CLI exit codes, release mode export (published-only, no triggers, only referenced settings, drafts reported, triggers), option validation and
injection resistance, determinism, and, importantly, **the generated sources are compiled with `-Werror` and run in a separate JVM**:
`check`, `run` (calling a local HTTP server through the real `http` connector with a secret from the environment) and `serve`.
Mutation-checked: 24 of 25 mutants of the embed and publish code were killed; the survivor (zip timestamp) became a test.

**Not verified:** the generated `pom.xml`, `Dockerfile` and `kubernetes.yaml` have never been run (no Maven, Docker or cluster here);
the REST resource compiles against stubs only; the Studio card is parse-checked only; the embedded runtime has never been used with
a real external service, agent runtime or under load.

## `doctor`

`java -jar app.jar doctor [--live] [--json]` (STANDALONE and SERVICE targets) lists what is wrong or risky: missing secrets, an unwritable `WAYANG_STATE_DIR`, no API key, no token cap,
chat triggers without an allow-list, rate limit or approvals, an invalid or plain-http model URL, schedules (with the one-copy warning). `--live` also makes one read-only call per model provider and per Telegram/Slack bot token.
Exit code 0 unless something failed. Findings name secrets, never print values, and probe errors are reported by kind only. The GAMELAN target has no `doctor` command (it is a Quarkus service); run it from a STANDALONE build of the same bundle.
Step-by-step real-world verification: `docs/SMOKE.md`. Tested with fakes and by running the generated project's `doctor`; `--live` has never been run against the real providers.

## Triggers in a release

Enabled triggers of the project travel in the bundle and are served by the generated service (`serve`), with the same rules as the design-time trigger service:

* **Webhook** `POST|GET /hooks/<id>`, no API key (it has its own authentication).
  * Shared-secret webhooks read `X-Wayang-Secret` and compare it in constant time with secret **`trigger.<id>`**, i.e. `WAYANG_SECRET_TRIGGER_<ID>` or a file `trigger.<id>` in `WAYANG_SECRETS_DIR`. The secret shown once at design time cannot be carried (only its hash exists), so choose a new one for the release. With no secret configured every call is refused with the same 401 as an unknown trigger.
  * Provider webhooks (`config.auth`: `slack`, `whatsapp`, `github`) are verified by the provider's signature, answer handshakes, and are de-duplicated by event id (last 5,000 per trigger). Their secrets are `${secret:NAME}` references like any other.
  * Body at most 1 MB, event payload at most 64 KB. Run input is `{event, trigger}`.
* **Poll** (`telegram`, `gmail`, `imap`, `rss`): every `everySeconds` (5..86400), at-least-once (the cursor moves only after the whole batch started runs), exponential backoff on failure up to 1 hour, errors masked of secret values. Set `WAYANG_STATE_DIR` to keep cursors across restarts; without it a restart starts from no cursor.
* `SCHEDULE` triggers (cron, see `docs/TRIGGERS.md`) are carried too; the release validates the cron at load and keeps the last run in `WAYANG_STATE_DIR`.
* `GET /v1/triggers` (API key) shows per trigger the last poll time, failure count and last error; never configuration.
* `GET /v1/ratings` (API key) shows the thumbs up and down pressed on chat replies (triggers with `ratings: true`), per trigger: counts only, no chat ids and no text. Kept in `ratings.log` in `WAYANG_STATE_DIR` when set, so a restart keeps them; otherwise in memory.
* The generator adds `wayang-connectors` when triggers need it and wires only the poll sources and providers used. Unknown sources or providers refuse the release. `check`/`/readyz` count missing trigger secrets.

Limits: poll cursors are per process (one replica only, or each replica polls the same source and runs every event); webhook runs are in memory like all runs; nothing here has run against real Slack, WhatsApp, GitHub, Telegram, Gmail or IMAP. Only a local RSS feed and a local webhook caller were used in the tests.

## The GAMELAN target (durable runs)

> **Quarkus versions.** Wayang, Gamelan and all generated releases require JDK 25; Quarkus-backed Wayang/Gamelan targets run on Quarkus 4.0.1 (decided 2026-12-19). The root Maven compiler release is 25 and plain-JAR, SERVICE, EMBEDDED and REMOTE release targets all compile for Java 25; `quarkusVersion` defaults to 4.0.1 for Quarkus-backed engines. Quarkus 4 serves REST with Jackson 3 (`tools.jackson`) and no longer provides the Jackson 2 `ObjectMapper` bean that the Gamelan SDK jars inject, so a `REMOTE` release carries a small bridge, `LegacyJacksonProducer` (a `@DefaultBean`, like the one in `wayang-api-rest`). `gamelanVersion` still defaults to 0.1.1: use a Gamelan build made on Quarkus 4 (the one in this repository's e2e is built from Gamelan `main`). Standalone and service releases do not use Quarkus, but they still require JDK 25 because their generated artifacts depend on Wayang modules compiled for Java 25.

> **Protobuf.** The generated pom also manages `protobuf-java` at 4.35.1. The Gamelan SDK's gRPC classes are generated with that version and refuse to load against an older runtime, and a Quarkus BOM can manage an older one, so without the override the release failed at start with `Detected incompatible Protobuf Gencode/Runtime versions` (found by `.github/scripts/e2e-gamelan-release.sh`).

`target: GAMELAN` generates a **Quarkus** project instead of a plain jar. Its runs are Gamelan's, so they survive a restart of the
service; everything else is the same API (`/v1/...`, `/hooks/<id>`, `/healthz`, `/readyz`) and the same triggers.

**`engine` picks where the Gamelan engine runs.** Without it a `GAMELAN` release is `EMBEDDED`: the engine runs inside the release's own JVM and keeps
its state as files under `WAYANG_DATA_DIR` (one process, one replica, no broker, database or Redis; needs JDK 25 and Quarkus 4.x, so `quarkusVersion`
defaults to 4.0.1). That is the simple edition for demos, desktops and small installs. `engine: REMOTE` is the explicit choice for a Gamelan server you run,
reached over gRPC and HTTP (Quarkus 4.0.1 by default, the setup described next). The default changed from `REMOTE` to `EMBEDDED` on 2026-12-16, after the
embedded release passed the restart test in CI (same ticket and token after `kill -9`, run completes); send `"engine": "REMOTE"` to keep the old shape. The
other targets have no Gamelan engine, and `engine: EMBEDDED` with them is refused. How waits behave after a restart (`WAYANG_WAIT_DURABILITY`) is in
`docs/architecture/DEPLOYMENT-MODES.md`.

How it works:
* The project depends on `wayang-gamelan-worker` (the Wayang executors, the plan-to-Gamelan mapper and `GamelanReleaseEngine`; no
  api-core, no REST adapter), `wayang-embed`, `gamelan-sdk-executor-remote` and `gamelan-sdk-client-remote`. `application.properties`
  indexes those jars so Quarkus finds the executors, and registers them with the engine over gRPC.
* At start `ReleaseApp` deploys each process to Gamelan as `release~<process>` with version `<published>-<hash of the document>`
  (so a re-release with changed content never runs the older definition Gamelan already holds). It retries for
  `WAYANG_GAMELAN_DEPLOY_MINUTES` (default 10) while Gamelan is unreachable; `/readyz` is 503 until the deploy worked or while a
  secret is missing. Gamelan being down answers 503 on `/v1`, without endpoint details.
* Configuration: `WAYANG_GAMELAN_ENDPOINT` (required), `WAYANG_GAMELAN_API_KEY`, `WAYANG_GAMELAN_GRPC_HOST/PORT`,
  `WAYANG_GAMELAN_JWT_ENABLED/JWT`, plus all the usual `WAYANG_*` variables. The Gamelan engine must accept the tenant `release`.
* Decisions and agents come from the bundle (tenant-qualified `release/<id>`); other tenants' references resolve to nothing.

Limits: human tasks, timers and message waits are **parked in the process that ran the node** (as in the design-time adapter), so keep
**one replica** when a workflow waits; after a restart Gamelan re-dispatches the node and it re-attaches. Poll-trigger cursors are
per process (`WAYANG_STATE_DIR`). There are no `check`/`run`/`info` commands. **Not verified:** `GamelanReleaseEngine` was tested only
against an in-memory fake of the Gamelan client; the generated Quarkus sources were compiled with `javac` against stubs for Quarkus/CDI
only; the pom, Quarkus build, gRPC registration, Dockerfile and manifest were never built or run, and nothing ran against a real Gamelan.
Assumptions to check live: status strings, the "already exists" error on redeploy, the 404 text, that the engine accepts tenant `release`.

## Agents in a release

A release has no agent platform, so agent tasks run in `LlmAgentInvoker` (wayang-embed, JDK HTTP only): a tool-calling loop against a chat model.

* `model` is `provider/model`: `openai`, `openrouter`, `groq`, `together`, `mistral`, `deepseek`, `ollama`, `vllm` (OpenAI-compatible chat API) or `anthropic` (Messages API).
* **Key:** secret `llm.<provider>.api-key` (`WAYANG_SECRET_LLM_<PROVIDER>_API_KEY`); not needed for `ollama`/`vllm`. The bundle names the keys it needs, so `check` and `/readyz` report a missing one. **Endpoint:** `WAYANG_LLM_<PROVIDER>_URL`, else the provider's default. Both are the operator's: a workflow cannot point an agent at another host. The key goes only to that endpoint and is masked in errors.
* **Tools** are the agent's declared tools: `type` is a connector of the release, `config` its configuration (`${secret:}`/`${config:}` resolved; `parameters` is the JSON schema shown to the model), the model supplies the arguments. A tool of `type: "agent"` calls another saved agent of the release (see [AGENT-AS-TOOL](architecture/AGENT-AS-TOOL.md)); the operator bounds it with `WAYANG_SUBAGENTS_MAX_DEPTH`, `WAYANG_SUBAGENTS_MAX_CALLS` and `WAYANG_SUBAGENTS_MAX_TOOL_CALLS`: it needs no connector, the callee is carried in the release, and a cycle, a missing callee or a callee with approval-gated tools refuses the release; the Gamelan target refuses any release with such a tool. A tool without such a connector, or listed in `requireApproval`, is **not run** (a release cannot pause an agent for a human): the model is told so.
* `maxSteps` bounds model calls and `timeoutSeconds` the whole run; tool output is cut at 20,000 characters. Options: `temperature`, `maxTokens`.
* Result: `output`, `steps`, `toolCalls`. Failures from the model endpoint fail the node (the engine's retry policy decides about retrying).

Not verified: tested against scripted fake replies and one local HTTP server speaking the OpenAI shape; **never against a real OpenAI, Anthropic, Ollama or other model**, so real-world response quirks (streaming-only models, tool-call formats of other servers, rate limits) are untested. No conversation memory across runs, no streaming, no token accounting.

Connectors named by an agent's tools (`type`) are wired into the release even when no process calls them. A tool type with no connector is not a release error: the agent is told it has no such tool.

## Digest and signature of the archive

`POST /api/v1/projects/{id}/release` answers with the zip and two headers a registry or the Console can record and check:

* `X-Wayang-Release-Sha256`: SHA-256 (hex) of the archive. The archive is deterministic: the same published project, options and settings give the same bytes.
* `X-Wayang-Release-Signature`: only when the server has a workspace signing key (`wayang.workspace.signing-key-file`): HMAC-SHA256 over `wayang-release-v1:<sha256>`, hex. The label keeps it from ever being valid as a bundle signature.

The HMAC is symmetric: it proves origin only to a party that holds the same key. For a signature **anyone** can check, configure Ed25519 keys:

```
wayang.release.signing-private-key-file=/run/secrets/release-signing.pk8.pem   # PKCS#8, PEM or base64
wayang.release.signing-public-key-file=/etc/wayang/release-signing.pub.pem     # X.509, PEM or base64
```

Both or neither (files only, never inline); the pair is checked against each other on first use and a mismatch refuses to release. Responses then add `X-Wayang-Release-Signature-Ed25519` (base64 over the same statement `wayang-release-v1:<sha256>`) and `X-Wayang-Release-Key-Id` (first 16 hex characters of the SHA-256 of the public key). A registry or the Console verifies with `ReleaseSigner.verify(zip, signature, publicKey)` or any Ed25519 implementation; key rotation is by key id. Generate a pair with `openssl genpkey -algorithm ed25519` (private, PKCS#8 PEM) and `openssl pkey -pubout`.

Limits: the signed server's bundle also carries `integrity.hmac` when an HMAC key is set, so a signed and an unsigned server produce different archives for the same project. Nothing yet pulls from a registry; the Console hand-off beyond these headers is open.

## An agent on its own

A bundle whose only definitions are AGENTs (no process) releases as a **standalone agent service** (`STANDALONE` or `SERVICE` target; the Gamelan target needs a process). Nothing is invented in the bundle: at start the runtime wraps each agent in a one-node plan that is not listed as a process.

```
GET  /v1/agents
POST /v1/agents/{id}/chat   {"message": "...", "chatId": "..."}   ->   {"agent", "chatId", "reply", "runId", "status"}
```

`chatId` (1-128 characters of letters, digits and `. _ : @ -`) is optional; without one each call is its own conversation. The agent's memory key, persona and guardrails apply exactly as in a workflow (the plan is a normal agent task). Templates see the message as `event.text` (also `event.message`, `message`, `input`) and the conversation as `event.chatId`/`chatId`. `message` is at most 16,000 characters; the API key rules are those of the rest of `/v1`. A model failure is a 502 with the run's error. Each call is a run and appears in `GET /v1/runs`. Not covered: streaming replies, and chat on the Gamelan engine (a durable engine keeps processes only).

## Agent memory

An agent with `options.memory: {key: "{{ event.chatId }}", turns: 10}` is given the last `turns` exchanges of the conversation `key` names
(rendered from the run's variables) and adds each new one after it answers. What is kept is only what the person said and what the agent
answered, never tool output, cut to 8,000 characters per message, private to tenant + process + agent, and dropped after 30 days. The
model's chat history is those exchanges in order (OpenAI-compatible and Anthropic providers). Where it lives: the server keeps it in memory,
or in the database table `wayang_agent_memory` with `wayang.store=jdbc` (shared by replicas); a release keeps it in memory, or in files under
`WAYANG_STATE_DIR` (`memory-<hash>.json`, one process only), which survives restarts. It holds chat text: protect that directory like the
secrets directory. Agents run by the Andalus adapter receive the history in `input.history` but the adapter does not use it yet. There is no
summary of old turns: the oldest exchange simply falls off.

## Agent persona and guardrails

Two more optional `options` of an agent, both validated when the definition is saved or published (a malformed one is a 422, not a run-time surprise):

* `options.persona: {role, tone, language, boundaries: [..]}` (each text up to 200 characters, up to 20 boundary lines, at least one field). It is
  put before the agent's system prompt as a fixed block (`Role:`, `Tone:`, `Reply in:`, `Boundaries (never do these):`). Persona text is literal: it is
  not run through `{{ }}` templating. It steers the model; it is **not** a security control.
* `options.guardrails: {maxOutputChars, redact: [email, phone, card], blockedTerms: [..]}` is **enforced by Wayang on what the agent returns**
  (every text value of its result), on every runtime that uses the agent step, whatever the model does: a value containing a blocked term
  (case-insensitive) is replaced by `[withheld by a guardrail]`, then emails, phone numbers and Luhn-valid card numbers are replaced by
  `[email removed]` and so on, then the value is cut to `maxOutputChars` (1..100000). Redaction is pattern based and best effort: it misses unusual
  formats and a long digit run can be taken for a phone number. It applies before the answer is remembered by agent memory. It does not filter
  the prompt sent to the model, tool arguments, or tool output, and it does not replace `maxSteps`, `timeoutSeconds` or `requireApproval`, which
  the runtime (Andalus adapter: not enforced by Wayang, see `AndalusAgentInvoker`) honours.

Verification: unit tests for both records and the handler; the handler test runs only in CI (no Quarkus/Maven here); not exercised against a real model.

## Agent tool checks at validate and publish

Saving-time validation of an agent (the editor's Validate, and the 422 on publish) also checks each tool: it needs a `type` (the connector it calls),
`config.parameters` must be a JSON object, every `${...}` must be a well-formed `${secret:NAME}` or `${config:NAME}`, and a text under a
credential-looking key (names containing `secret`, `password`, `apikey`, `authorization`, `credential`, `cookie`, or ending in `token`) must be
made of such references (optionally after `Bearer ` or `Basic `), never a literal. A finding names the tool and the config path and never repeats
the value. Not checked: whether the named secret exists, and whether the connector type is wired into the release; both are still answered at run time
(the model is told the tool is unavailable). Keys such as `maxTokens` are not treated as credentials, and nothing under `parameters` is.

## Verifying a downloaded release

Before deploying an archive, check it against a public key you provisioned yourself (never one the server names):

```
java -cp wayang-publish.jar tech.kayys.wayang.publish.ReleaseSignatureVerifier release.zip signer.pub "$SIGNATURE_ED25519" "$SHA256"
```

It prints `verified sha256=...` (exit 0) or `NOT verified: ...` (exit 1). `$SIGNATURE_ED25519` and `$SHA256` are the `X-Wayang-Release-Signature-Ed25519` and `X-Wayang-Release-Sha256` response headers. It checks bytes and signature only; it does not extract or run the archive. The same class is usable from a deployment handler (`verify(Path, PublicKey, signature, sha256)`).


## Connector tools, skills and generated-runtime packaging

In Agent Builder, a connector is exposed through named agent tools. The same connector implementation may also appear as a deterministic Integration / ESB node. Skills add reusable instructions and may contribute tool definitions; published AGENT/SKILL definitions are carried into the release, and the embedded runtime expands the referenced skill instructions and tools. The connector types those tools name are wired into the release (with their optional module); a tool whose type is not available in the release fails generation with the definition and tool named, rather than shipping a tool that can never run.

The current `GET /api/v1/catalog/tools` catalog exposes registered connector types with built-in/extension metadata. This is connector-type discovery, not yet connected-account operation discovery. The future operation-level flow must discover actions from a configured tenant/project connection, filter by granted scopes, and require the author to explicitly bind each operation to the agent. Selecting a skill must not itself grant connector permissions.

The target release compiler resolves the selected skills, tool bindings, exact connector operation/schema versions and transitive runtime dependencies into an immutable capability lock. The generated runtime carries only the selected connector implementation closure and runs without Studio or marketplace access. Secret/config/OAuth values are never packaged; only opaque references and required scopes travel with the release, and credentials are resolved from the deployment environment. The full connected-account discovery and minimal operation-level dependency lock are not yet implemented; see [Agent Tools, Skills and Release Lifecycle](architecture/AGENT-TOOLS-SKILLS-AND-RELEASE.md).


## Studio authoring distribution versus generated application

The authoring environment and the generated application are different products at different lifecycle stages.

- **Studio distribution:** broad, integrated and authoring-oriented. It makes all supported design-time realms and tooling available, even if the current project uses only one. A monolithic Studio deployment is acceptable and is the preferred simple authoring experience.
- **Source project:** portable, versioned design intent. It records the domain documents, capability references, connection/secret references, tests and published versions. It is not a production runtime.
- **Generated application:** narrow, immutable and deployment-oriented. The compiler resolves the exact selected dependency closure and emits the application artifact, lockfile, configuration contract, deployment manifest and provenance. It excludes unused Studio realms and authoring dependencies.

### Target deployment choices

| Option | Intended result | Current implementation caveat |
|---|---|---|
| Standalone application | One self-contained application for local/edge/single-host execution, independent of Studio and Console | The STANDALONE release target exists; see the release verification caveats |
| Microservices | Several independently deployable services/workers derived from explicit project boundaries and scaling needs | The current SERVICE target creates an HTTP service; that alone does not implement arbitrary multi-service decomposition, distributed placement or discovery |
| Microservices with Wayang Console | Generated services registered with the separate Console for inventory, deployment coordination, desired/observed state and fleet operations | Console integration is a target architecture; do not claim it is complete merely because a release archive or inventory endpoint exists |

Console is a management plane, not an execution dependency. Generated services must continue to run if Studio, the marketplace or Console is unavailable. The deployment profile must preserve the design's domain semantics and declare any durability, scaling, state-store, engine and availability guarantees it can actually provide.

For the target architecture, see [Studio Authoring to Generated Applications](architecture/STUDIO-AUTHORING-TO-GENERATED-APPLICATIONS.md).

## Production topology direction

The existing STANDALONE, SERVICE and GAMELAN targets remain the current release contract. The broader target direction—including full/slim monoliths, focused application services, multi-artifact distributed releases and a future Kubernetes Operator—is documented in [Composable Plugins and Production Release Architecture](architecture/COMPOSABLE-PLUGINS-AND-RELEASE-TOPOLOGIES.md). A component lock is not proof of a minimal runtime: the generated Maven/SBOM dependency graph must be checked independently, and the current broad transitive runtime dependencies remain a known limitation.

## Verifying release signatures in Studio

When the server is configured with both `wayang.release.signing-private-key-file` and `wayang.release.signing-public-key-file`, the release ZIP response includes `X-Wayang-Release-Signature-Ed25519` and `X-Wayang-Release-Key-Id`. Studio verifies the Ed25519 signature over the UTF-8 statement `wayang-release-v1:<lowercase SHA-256 hex of the exact ZIP bytes>`. The key ID is the first 16 lowercase hex characters of SHA-256 over the public key's DER-encoded X.509 SubjectPublicKeyInfo.

Studio does **not** trust a public key delivered by the same response. Configure the trusted public-key registry independently at Studio build time:

- `WAYANG_RELEASE_TRUSTED_KEYS`: JSON object mapping each 16-character key ID to the base64-encoded X.509 DER public key.
- `WAYANG_REQUIRE_RELEASE_SIGNATURE=true`: reject unsigned archives. The default is false to preserve compatibility with installations where release signing has not yet been enabled; unsigned downloads are then clearly labelled as unverified.

Example Flutter build argument shape (replace both placeholders with values derived from the operator-managed public key):

```sh
flutter build web \
  --dart-define='WAYANG_RELEASE_TRUSTED_KEYS={"<key-id>":"<base64-x509-der>"}' \
  --dart-define=WAYANG_REQUIRE_RELEASE_SIGNATURE=true
```

An invalid signature, malformed signature metadata, or unknown key ID always blocks saving. A matching `X-Wayang-Release-Sha256` is a separate byte-integrity check; it does not authenticate the publisher. If that digest header is missing, Studio does not claim the ZIP digest was checked. For key rotation, distribute the new public key to Studio's trusted registry before switching the server to the corresponding private key. Keep private signing material in operator-controlled secret storage; never embed it in Studio or return it in HTTP headers.
