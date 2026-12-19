# Deployment modes of a generated release

> Status: the **standalone default is decided** (owner, 2026-12-09) and **built**: a `GAMELAN` release is `EMBEDDED` unless you ask for `REMOTE` (2026-12-16), and it passes the restart test in CI. The enterprise topologies (`cluster`, `distributed`) are **proposed** and not built. It answers: which deployment options a release should offer, which is the default, and how Wayang, Gamelan and Andalus fit together. Facts about today are from `docs/RELEASE.md`; facts about Gamelan are from its repository at 0.1.1 and have not been run from Wayang.

## Today

| Target | What it is | Runs | Durable runs |
|---|---|---|---|
| `STANDALONE`, `SERVICE` | JDK-only jar, Wayang's reference engine in the process | in memory | **No**: a restart loses waiting runs (`WAYANG_STATE_DIR` keeps cursors, schedules, memory, ratings, not runs) |
| `GAMELAN` | Quarkus project, Wayang's worker plus the Gamelan SDK **remote** clients | on a Gamelan service you run (`WAYANG_GAMELAN_ENDPOINT`) | Yes, Gamelan's |

So there is no option that is durable *and* needs no other service, and the one durable option cannot be tried without a Gamelan server. Wayang must not grow a second durable engine (project rule), so durability has to come from Gamelan in both cases.

## Proposal: two axes, three named profiles

Two choices are independent: **where the engine runs** (in the release's own process, or a Gamelan service) and **where its state lives** (memory, local files, a shared database). Offering every combination is a support burden, so the release names three profiles:

| Profile | Engine | State | Replicas | For |
|---|---|---|---|---|
| `standalone` (**default**, decided) | Gamelan **embedded** in the release's JVM (Gamelan's local SDK, same-JVM transport) | local files (or embedded H2) under `WAYANG_STATE_DIR` | 1 | one service that owns everything: a laptop, a VM, one container with a volume. Runs survive a restart. |
| `cluster` | Gamelan as **its own service** (remote SDK, today's `GAMELAN` target) | Gamelan's: PostgreSQL, Kafka, Redis (its `distributed`/`production` contracts) | N workers | enterprises, microservices, cloud native: the release is a worker and client of a shared engine |
| `light` | Wayang's reference engine, JDK-only, as today's `STANDALONE`/`SERVICE` | memory | 1 | CLI tools, edge, tests, Studio test runs, anything where a Quarkus runtime is too heavy and losing waiting runs is acceptable |

`standalone` and `cluster` run **the same worker code** (`ReleaseComponents`, the agent, connector and sub-agent wiring, all behind Gamelan's executor SPI). The Wayang worker depends only on Gamelan's `-core` SDK jars; what differs is the transport pair (`gamelan-sdk-client-local` + `gamelan-sdk-executor-local` versus the `-remote` pair) and the persistence and runtime-contract configuration. That is why this is cheap: a different pom and `application.properties`, not a different program. The same bundle runs in any profile; the profile never changes what a workflow means (see COMPOSABLE-PLUGINS-AND-RELEASE-TOPOLOGIES).

Why `standalone` is the default: the largest documented limitation of a generated release today is "runs are lost on restart", and the person who generates a release with no further choices should not meet it in production. The price is Quarkus instead of a plain jar, a bigger image and slower start, and a Quarkus version pinned to what Gamelan is built against (3.32.2 today); `light` stays for those who cannot pay it.

## Operating practice per profile

* **Same operational surface everywhere**: `/healthz` and `/readyz` (ready only when the engine and, in `cluster`, the Gamelan endpoint answer), `doctor`, API key, secrets only as `${secret:NAME}`, the same logs and audit. A profile may add checks, never remove them.
* **`standalone`**: one writer for the state directory. In Kubernetes: `replicas: 1`, `strategy: Recreate`, a PersistentVolumeClaim for `WAYANG_STATE_DIR`, graceful shutdown that stops taking new runs first. Back up the directory (it holds conversation text and run state: protect it like a database). Not highly available by design; say so in the generated README.
* **`cluster`**: Gamelan is operated separately (its own docs for PostgreSQL/Kafka/Redis); the release carries only endpoint, API key and tenant. Workers scale horizontally; a worker that waits holds its node, so keep the documented one-replica rule for waiting workflows until Gamelan's re-dispatch is proven for it (docs/RELEASE.md, GAMELAN target).
* **Moving between profiles**: the bundle and its definitions move unchanged; **in-flight runs do not**. Drain (let waiting runs finish or cancel them), then switch. No run export or import is promised.
* **Choosing**: at release time, as an option next to the target (`engine: embedded | remote`; `light` is today's `STANDALONE`/`SERVICE`). The artifact differs, so it is not a runtime switch. Studio shows the three profiles with what each gives up.

## What is not known yet (this is why the first step is a spike)

1. **Whether Gamelan's local SDK composes in a generated project.** `gamelan-runtime-standalone` is a full Quarkus application (REST, gRPC, H2, plugin upload), not a library. The local SDK clients call the engine's `WorkflowRunManager` directly, so what a release needs is engine-core, runtime-core and a persistence module on the classpath, as Gamelan's own `offline-agent` profile lists (`gamelan-engine-spi`, `-engine-core`, `-runtime-core`, `-runtime-standalone`, `-sdk-client-local`, `-sdk-executor-local`). Whether that starts without the rest of the standalone runtime, under Quarkus 3.32.2, is unverified.
2. **Whether runs survive a restart there** with the file store (`gamelan.workflow.persistence.store=file`): a claim from Gamelan's docs, not yet shown from Wayang.
3. **Whether a waiting node re-attaches** after a restart in the embedded transport as the docs say it does for the remote one.
4. How much heavier the embedded release is (image size, start time, memory), measured, not guessed.

## Steps

1. **Spike, in CI**: a hand-written pom (not yet generated) that adds the embedded Gamelan modules to the worker, started in the `java` job. Acceptance: start a process that reaches a user task, stop the process, start it again, complete the task, and the run finishes. If that fails, the finding changes this document before anything is generated.
2. `ReleaseOptions` gets `engine` (`EMBEDDED`/`REMOTE`, only for `GAMELAN`); the pom and `application.properties` templates swap the transport pair and persistence settings; goldens; `ReleaseSmokeGenerator` builds both; the restart test above runs on the generated project.
3. Make `EMBEDDED` the default for new releases, update `docs/RELEASE.md`, the generated README (HA statement, PVC, backup), the Kubernetes manifest (`Recreate`, PVC) and Studio's release dialog.
4. `cluster`: keep today's remote mode, add a start-up smoke against a stub Gamelan endpoint (what the release does when the endpoint is missing or slow must be decided: not ready, never crash-looping).

## Decided: `standalone` is the simple release

`standalone` is for the community, demos and a desktop: **one artifact, one command, no other service**. It trades high availability and horizontal scale for simplicity, says so in its README, and is not the enterprise answer. State is **files** under `WAYANG_STATE_DIR` (no extra dependency, and what Gamelan's own `offline-agent` contract requires); H2 only if the spike shows files cannot do it. Simple does not mean unguarded: the floor below holds in every profile.

### The armor floor (every profile, standalone included)

Already true of a generated release today (docs/RELEASE.md): API key on `/v1` and `/metrics`, `/healthz` and `/readyz`, JSON request logs and audit lines without secrets, Prometheus `/metrics`, graceful drain on SIGTERM, W3C `traceparent` correlation, a rate limit, bounded request sizes, secrets only as `${secret:NAME}`, `doctor`. The Gamelan-embedded release must keep every one of these (its HTTP service is the same one).

Done: **an OpenAPI document** served by the release itself (`GET /v1/openapi.json`, built per release; `OpenApiTest` fails when a documented route stops existing; the reverse, a route missing from the document, is not detected because the routes are hand-written). Also done: **OpenTelemetry span export** (off by default; `OTEL_EXPORTER_OTLP_ENDPOINT`, OTLP/HTTP JSON, one server span per request, never blocks a request; docs/RELEASE.md). Still missing for standalone: child spans for process nodes and connector calls, and sampling.

## Enterprise: suggestion

Not one enterprise model per piece of infrastructure. The useful question is **which of the three services share a process**; infrastructure (discovery, sidecar, mesh, ingress) is a property of the platform the same artifacts run on, not a mode.

The ecosystem is Wayang (the generated application: workflows, connectors, triggers), Gamelan (durable workflow engine) and Andalus (agent runtime). Each can be in the release's process or a service of its own:

| Topology | Wayang | Gamelan | Andalus (agents) | When |
|---|---|---|---|---|
| `standalone` | the release | embedded | in-process (`LlmAgentInvoker`) | community, demo, desktop |
| `cluster` (**enterprise default**) | N stateless workers | **one shared service** (HA, PostgreSQL) | in the worker | most enterprises: scale the workers, operate one engine |
| `distributed` | N workers | shared service | **its own service** (`AndalusAgentInvoker` over the network) | agents scale or are governed apart from workflows: GPU pools, a separate team, a separate trust zone |

Why these three and no more: `cluster` is the point where coupling stops costing anything (an agent call is a function call, a failure domain is one pod) while the part that needs HA, the engine, is shared and durable. Decouple Andalus (`distributed`) only when its scaling, ownership or trust differs from the workflow's, because each decoupling adds a network hop, a failure mode and an auth boundary to every agent call. Splitting Wayang itself into several releases (one per bounded workflow) needs no new topology: they are several `cluster` workers on the same engine. `light` stays outside the table (no engine at all).

**`distributed` is blocked upstream today**: Andalus has no implementation of `ExecutionService.startAgent`, the call `AndalusAgentInvoker` makes (docs/architecture/AGENT-AS-TOOL.md). It stays a design target until that exists; nothing in `standalone` or `cluster` depends on it.

### Enterprise production practice (checklist for `cluster` and `distributed`)

* **Platform integration, not Wayang features**: service discovery is the platform's (Kubernetes Service DNS; Consul where used); the release only takes endpoints as configuration and answers probes. A sidecar or mesh does mTLS, retries and traffic policy: the release must be mesh-friendly (plain HTTP behind the proxy, forwards `traceparent`, honours `Retry-After`, no TLS assumptions) and must not implement its own mesh. The optional Console registration (Management Agent, off by default) is orthogonal and never required to run.
* **Identity**: OIDC/JWT through Numu instead of the single API key, per-caller rate limits and quotas (the per-tenant token budget exists); the API key remains the community mode.
* **State**: PostgreSQL for the engine and for Wayang's own state (cursors, schedules, memory) instead of files, so any worker can die; Kafka/Redis as Gamelan's `distributed`/`production` contracts require.
* **Kubernetes**: immutable image by digest, non-root, read-only root filesystem, resource requests and limits, startup/liveness/readiness probes, `PodDisruptionBudget`, `NetworkPolicy`, rollout with `maxUnavailable: 0`, a horizontal autoscaler on engine queue depth or CPU, secrets from the platform (never baked in).
* **Supply chain**: provenance and verified artifacts already exist for a release (RELEASE-PROVENANCE-RESOLUTION); add an SBOM and signature verification at deploy time.
* **Observability**: OTLP spans (the same setting as `standalone`), RED metrics, audit stream to the platform's log pipeline, dashboards and alerts shipped as examples.
* **Operations**: one runbook per topology (upgrade, rollback, backup and restore, drain), and a documented, tested upgrade order (engine before workers).

## What "embedded Gamelan" turns out to mean (read from Gamelan 0.1.1, not run)

* The engine is **`gamelan-engine`**, a heavy Quarkus module (PostgreSQL and Hibernate Reactive, Kafka, Redis, gRPC and OpenTelemetry clients, JWT, fault tolerance). The **file** repositories (`FileWorkflowRunRepository`, history, recovery lease, definitions) and the in-memory ones live in `gamelan-runtime-core`. `gamelan-runtime-standalone` is that engine plus runtime-core, configured as: `gamelan.workflow.persistence.store=file`, `gamelan.executor.transport=LOCAL`, `gamelan.event.publisher.family=local`, `gamelan.scheduler.mode=local`, `gamelan.agent.context.store=file`, `gamelan.runtime.capabilities.contract=offline-agent`, H2 for JDBC, Hibernate Reactive disabled. It is an application, not a library.
* The local SDK is small (`LocalWorkflowRunClient` calls `WorkflowRunManager` directly; `LocalExecutorRuntime` finds `@Executor` CDI beans in the same JVM). Wayang's worker already depends only on the `-core` SDK jars, so the **client side is a small change**: a local counterpart of `GamelanClients` (today `new GamelanClients(endpoint, apiKey, timeout)` over the remote SDK).
* The **cost is the engine's dependency weight** in a release that is supposed to be simple, and whether its beans start without the rest of the standalone runtime. Gamelan's `examples/gamelan-test-standalone` is outdated (it names artifacts that no longer exist) and talks to the engine over REST, so it is not a recipe.

Three compositions, to be decided by the spike, in this order of preference:

| | How | For | Against |
|---|---|---|---|
| **A. one JVM** | the release is a Quarkus app with `gamelan-engine`, `gamelan-runtime-core`, `gamelan-executor-registry`, the local SDK pair and the worker, configured like the standalone runtime above | the cleanest "one artifact, one process, one command" | heaviest jar; the engine's extension set and config must coexist with the release's; unproven |
| **B. one artifact, two processes** | a launcher starts Gamelan's standalone runtime on loopback and the release connects with today's **remote** SDK | reuses the only path that already builds and is tested; engine and worker upgrade independently | two JVMs (memory), a lifecycle to supervise, the runtime jar or image must be fetched too |
| **C. one container, two processes** | same as B packaged as an image with a supervisor | simple for Docker users | not a desktop story; same costs as B |

Recommendation: spike A first because it is the product we want to hand to a person on a desktop; fall back to B if the engine cannot run beside the release's own HTTP service within a reasonable size and start time. Whichever wins, the profile's contract (same API, same armor, runs survive a restart) is the same and the choice stays inside the generated pom and `application.properties`.

## Finding: Gamelan's standalone runtime, probed (2026-12-09)

`.github/workflows/gamelan-standalone-probe.yml` builds `gamelan-runtime-standalone` from Gamelan `main` and starts it as its own process on a directory store (run it by hand with `gh workflow run gamelan-standalone-probe.yml`; `gamelan_ref` probes another branch). What it showed, in the order the runtime failed:

1. **It does not start with its shipped defaults.** Four settings have no value: `gamelan.engine.id` (`${random.uuid}`), `gamelan.recovery.distributed-lease.owner-id`, `gamelan.workflow.wakeup.dead-letter-audit.retention.lease.owner-id` and `gamelan.workflow.wakeup.outbox-owner-id`. Giving them values (`GAMELAN_*` environment variables) is enough to get past that.
2. **It contradicts its own capability contract.** The shipped `offline-agent` contract wants a file task queue and an in-memory retry manager; the runtime wires `RedisTaskQueue`, and it tries to reach Redis on 6379 even with `gamelan.scheduler.mode=local`. Selecting the `standalone` contract (`GAMELAN_RUNTIME_CAPABILITIES_CONTRACT=standalone`) starts it, but only with a Redis present, so "no infrastructure" does not hold today.
3. **The file store could not write a definition.** `Jackson2ObjectMapperProducer` returned a bare `ObjectMapper`, so the first `Instant` failed with HTTP 500. Fixed in Gamelan PR #137 (`JavaTimeModule`); with that branch the definition is accepted (HTTP 200).
4. **Creating a run returned HTTP 500 with nothing in the log.** The cause: the run repositories take a lock and then `await()` inside it, and the REST resource ran on the event loop ("The current thread cannot be blocked"). Gamelan PR #149 logs the cause of unhandled 500s and #150 makes the run resource `@Blocking`.
5. **With 1-4 worked around, restart durability holds.** Built from the #150 branch and started on a directory store: a run waiting on a task no executor takes was still `RUNNING` after `kill -9` and a restart on the same directory, its definition, history and snapshot were readable, and cancelling it afterwards worked. Only port 3100 was open. This was one run with one waiting task; timers, signals, human tasks and crash points other than an idle kill are not tested.

**Update (2026-12-10): items 1-4 are fixed on Gamelan `main`** (PRs #137, #149, #150, #153, #161, #171). The probe now reports "starts with: defaults": no environment variables, no Redis, no broker, and a waiting run still `RUNNING` after `kill -9` and a restart on the same directory (definition, history and snapshot readable, cancel works). What it took, besides the earlier fixes: the Redis task queue and retry manager are built only for `gamelan.scheduler.mode=redis`; the Kafka event publisher is an alternative enabled only through `quarkus.arc.selected-alternatives`; the registry's logging-only publisher is a default bean; the standalone runtime excludes the Kafka protocol module and overrides the engine's `%prod` Kafka selection. Not verified: the distributed runtime's behaviour after the Kafka publisher change (no broker in CI), one run and one waiting task rather than a durability proof, and any load.

**Finding (2026-12-10): the standalone runtime cannot host a Wayang worker as a remote executor.** `.github/scripts/e2e-gamelan-release.sh` (workflow `gamelan-release-e2e`, dispatch only) starts a generated GAMELAN release next to the standalone runtime. What it showed, in the order it showed it:

1. The release failed its own start with `Missing or invalid source.workspaceSha256`: the test bundles carry the placeholder digest `deadbeef`. A test-fixture problem, fixed in the smoke generator; real bundles carry a 64-hex digest.
2. Then `Detected incompatible Protobuf Gencode/Runtime versions ... gencode 4.35.1, runtime 4.33.2`: **a real bug in every generated GAMELAN release.** The Gamelan SDK's gRPC classes are generated with protobuf 4.35.1 and the pinned Quarkus 3.32.2 BOM manages 4.33.2, so the release could not start. The generated pom now manages `protobuf-java` at 4.35.1.
3. Then the release starts, but registering its executors over gRPC fails (`gRPC connection lost, state: TRANSIENT_FAILURE`), and each retry then dies with `IllegalArgumentException: bound must be greater than origin` in the SDK's retry path (a second, separate Gamelan SDK defect; the failure is reported, not logged usefully). The cause of the first failure: **the standalone runtime listens on 3100 only.** Its pom excludes `quarkus-grpc` and its config sets `quarkus.grpc.server.enable=false` and the task stream off, so no environment variable turns a gRPC server on. It is built for executors in its own JVM (the local executor SDK).

Consequence: a remote-executor release (the GAMELAN target as generated today) needs the **distributed** runtime or a Gamelan with gRPC, not `gamelan-runtime-standalone`. For the `standalone` profile the Wayang executors have to run inside the Gamelan JVM (composition A: the worker's executors as local executors, loaded as a plugin or a library dependency), or the profile must run the distributed runtime with a local store. This is the question the next spike answers. Not yet checked: whether the distributed runtime runs with H2/files and no Kafka or Redis.

Consequence for the plan: composition A (one JVM) and B (two processes) both rest on this runtime, which is now usable as shipped for B. It needs JDK 25 and a Quarkus 4 application, so a Wayang release that carries it is a second process or container (B or C) unless A is proven; A is still unproven.

## Finding: the embedded engine, run for real (2026-12-12)

`engine: EMBEDDED` is generated (Wayang #1181) and the generated project builds with Maven on Quarkus 4.0.1 / JDK 25. `.github/scripts/e2e-gamelan-embedded.sh` (workflow `gamelan-release-e2e`) starts it as ONE process (only the Wayang port and a loopback Gamelan port listen), starts a run, kills the process with `kill -9` and starts it again on the same data directory. Running it for the first time found a chain of defects, each hidden by the one before it. Fixed on the Wayang side: the definition id (Gamelan assigns its own, a run started on `release~<id>` was refused; #1221, also a bug of the REMOTE target), the thread context class loader on HTTP pool threads (#1221), and **the six Wayang executors, which declared `supportedNodeTypes = {"TASK"}`** while the engine puts the executor type in that slot, so no task was ever accepted (#1256; the REMOTE path goes through the same runtime and had the same problem). Fixed in open Gamelan PRs (the embedded run needs all of them): #187 run repositories `await()` on the event loop, #217 the local executor sends results the engine cannot read and never sends heartbeats, #218 `ErrorSnapshot` cannot be serialised (a failed node could not be persisted), #219 `CompensationState` writes derived accessors the reader rejects. In the release's `application.properties` the second orchestrator is switched off (`quarkus.arc.exclude-types`): Gamelan registers two consumers of the run-updated event, the engine's and the portable core one (`framework-decoupling-audit.md` lists them as an open blocker), the core one has no `ExecutorDispatcher` here and fails the node, and which one wins is a race.

**Verified** with those branches combined (CI run 48926950030): the process starts, `/readyz` is 200, a run is created, its start event runs through the in-process executors and the run reaches its user task (`WAITING`, one ticket).

**Waits across a restart, decided 2026-12-12.** Before this change, after `kill -9` and a restart a run that was waiting for a person, a timer or a message stayed `RUNNING` without a ticket for at least 150 s (run 48927491183): the parked wait lived in the Wayang process (`PendingWaits` holds the executor's `Uni` emitter), Gamelan still had the node `RUNNING` and nothing hands it out again (stale recovery needs a node timeout and a retry policy). This is a trade-off, so it is a choice (`WAYANG_WAIT_DURABILITY`, embedded releases) and not one hard-wired behaviour:

| Mode | What happens after a restart | Trade-off | Status |
| --- | --- | --- | --- |
| `redispatch` (default) | The release reports every node attempt still `RUNNING` as `EXECUTOR_INTERRUPTED` before it is ready; Gamelan retries those at once whatever the retry policy (Gamelan #232), the node runs again and recreates its wait | Simple. With `WAYANG_STATE_DIR` set, tickets are kept in `waits.json` (`FileWaitRegistry`), so the re-dispatched node gets its **old ticket and token back** and a link already sent to a person stays valid; without it a person gets a new ticket and token. What the node did before it parked runs again (at-least-once). Sound only with one process on the runs | merged (Wayang #1271, Gamelan #232); the file registry is unit-tested (restart, corrupt file, bound, concurrency); the e2e that checks the same token returns has not run yet, CI runners were stalled |
| `none` | Nothing; the run stays `RUNNING` without a ticket until cancelled | For processes that never wait, or that handle it themselves | merged |
| `tickets` | Wayang persists each ticket (`FileWaitRegistry`) **and** completes the original Gamelan task (run, node, attempt) after a restart instead of running the node again | Meant for an engine without node-level waits. The embedded Gamelan has them (Gamelan #237), so `native` is this mode there: same ticket, node not run again, no extra state beyond the two files | **not offered** (decided 2026-12-18): refused at start with a message that names `native`. It would come back only for an engine without node-level waits, e.g. a `REMOTE` Gamelan older than #237 |
| `native` | The executor returns `WAITING` and the engine keeps the node as waiting (Gamelan #237); the ticket (`waits.json`) and what finishes the node (`wait-contexts.json`: the node and its variables, secrets stay as `${secret:NAME}`) are files under `WAYANG_STATE_DIR`. A finished wait is a `signal` aimed at the node; after a restart the same files complete it | **The node does not run again**, so nothing it did before waiting repeats. Needs `WAYANG_STATE_DIR` (the release refuses to start without it). One process only. A node with a `timeout` (ISO-8601, the same `policy.timeout` that limits an attempt) gets that limit as its wait deadline: Gamelan fails the node with `NODE_WAIT_TIMEOUT` once it passes (the node's retry policy then applies) and Wayang drops the ticket on its next sweep; a node without one waits forever. A timer's `dueAt` is not a limit, it is when the wait completes. Needs Gamelan with the wait deadline (PR #271). A gRPC executor cannot report `WAITING` yet | **merged**; passes the embedded e2e (see below) |

**Verified in CI (2026-12-14, `gamelan-release-e2e` run 49258720574 on `main`, Gamelan `main` at 22c5d2b).** The generated embedded release was built with Maven and started as one process; a run reached its user task; the process was killed with `kill -9` and started again on the same directories; the **same ticket and token** came back; completing the ticket returned 200 and the run ended `COMPLETED`. This passed in **both** `redispatch` and `native`. The worker tests (44) pass in the same job.

What that does **not** prove:
- That `native` does not run the node again. In the sample process the user task is the first node, so there is no earlier side effect to count; the script only prints the wait files (`waits.json`, `wait-contexts.json`) and the hand-back log lines (none in `native`). A process with a connector call before the user task is needed to show "one call, not two".
- Behaviour right after a restart under `redispatch`. The ticket is listed as soon as the release is up (it is in `waits.json`), but the node has to run again before the task can be completed. A first run of this check completed the ticket at once and got `404 No run is waiting on that task`; the next run got 200 at the first try. So an early completion can fail for a moment. The answer for that window is now `409` with `Retry-After: 2` and "the task is being restored after a restart; try again in a moment" (a ticket the release has never heard of is still `404`); the script retries and reports the time.
- Anything with more than one node waiting, timers, message waits, or a gRPC executor.

Earlier runs in the same stretch failed for reasons outside this change: Gamelan `main` did not compile (`TaskWorker` called four accessors the lease coordinator lacked: Gamelan #247) and its test sources did not compile (`RedisDelayedTaskPromoterTest`: #250); one run was cut short by Maven Central answering 429.
**The armour is exercised too (2026-12-18, `gamelan-release-e2e` run 50220108004, Wayang `e2e-embedded-armour`, Gamelan at 8dc0ecf; both wait modes).** After the wait scenarios the script stops the release with SIGTERM (it exits and logs `drained`), restarts it on the same data directory behind an API key and checks: `/healthz` and `/readyz` stay open; `/v1/*` and `/metrics` answer 401 without or with a wrong key; `/v1/openapi.json` is an OpenAPI 3 document that describes the run, task, health and metrics routes and carries the bundle digest; `/metrics` is Prometheus text with request counters (including the refused 4xx), latency, readiness and build info; requests are JSON log lines with a request id, method, path, status and duration; the key is in no log, metric or document. Not covered: OTLP trace export, rate limiting, and a request in flight during SIGTERM.

**Why `native` was not first (read in Gamelan `main`, 2026-12-12, before #237 added node-level waiting; kept for the record).** The engine has no node-level wait: `NodeExecutionStatus.WAITING` exists in the enum, but nothing sets it, and a node result cannot ask to wait. Waiting is **run-level**: `WorkflowRun.suspend(reason, waitingOnNodeId)` puts the whole run in `SUSPENDED`, it is started by an API call (`suspendRun` over REST, gRPC or the SDK), not by an executor, and a matching `signal` resumes it by merging the signal payload into the run's context variables (`resume(payload)` then re-evaluates progress), not into a node's output. Suspension and pending signals are persisted, so it would survive a restart, but a process with two parallel human tasks, or a human task next to a timer, cannot be expressed: the run is suspended as one. `native` therefore needs Gamelan to grow node-level waiting (a node result `WAITING` with a wait key, and a signal that completes that node with outputs); that is a request for the Gamelan owner, not a Wayang change. Recommendation now: build `tickets` next (it needs nothing from Gamelan), and raise node-level waiting with Gamelan if the other modes prove too weak.

`redispatch` is the default because it needs nothing but the engine's own retry path. It is deliberately not offered for REMOTE or cluster releases: there another worker may be on the node, and Gamelan's lease handles that.

Other things seen in the run: a Kafka producer keeps trying `localhost:9092` (the Kafka module is on the classpath and an outgoing channel is not bound to the in-memory connector; harmless, noisy), the engine's JPA entities warn about `JSONB` on H2 (unused with the file store), and Gamelan `main` itself did not compile `gamelan-engine` at 82ca14c (`TaskWorker` calls `dispatchTimeout()` and `TaskDispatchTimeoutException`, neither exists), which turns the `java` job red.

## Order of work

1. **Spike for `standalone`** (CI, composition A then B if needed): embedded Gamelan composed into the worker with a hand-written pom; acceptance: a process reaches a user task, the process is stopped and started again, the task is completed and the run finishes. The finding changes this document first if it fails.
2. `engine: EMBEDDED | REMOTE` in `ReleaseOptions`, templates, goldens, the restart test on the generated project; `EMBEDDED` becomes the default. **Done** (2026-12-16): `ReleaseOptions.of(...)`, the entry point of the API and Studio, gives a `GAMELAN` release `EMBEDDED` unless `engine` says otherwise. The 11-argument constructor used by the golden tests still means `REMOTE`.
3. The armor gaps: served OpenAPI, OTLP export. Generated README, Kubernetes manifest (`Recreate`, volume) and Studio dialog for `standalone`.
4. Only then `cluster`: today's remote target made production-grade against the checklist above (stub-Gamelan start-up smoke first).
5. `distributed` when Andalus can be called as a service.
