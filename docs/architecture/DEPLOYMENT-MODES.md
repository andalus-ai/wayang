# Deployment modes of a generated release

> Status: **proposed**, nothing here is built yet. It answers: which deployment options a release should offer, which is the default, and how Gamelan fits (embedded or as its own service). Facts about today are from `docs/RELEASE.md`; facts about Gamelan are from its repository at 0.1.1 and have not been run from Wayang.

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
| `standalone` (**default**) | Gamelan **embedded** in the release's JVM (Gamelan's local SDK, same-JVM transport) | local files (or embedded H2) under `WAYANG_STATE_DIR` | 1 | one service that owns everything: a laptop, a VM, one container with a volume. Runs survive a restart. |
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

## Questions for the owner

* Is flipping the default from the JDK-only jar to embedded Gamelan acceptable (the cost above), or should `light` remain the default and `standalone` be opt-in?
* Is H2 acceptable for the embedded store, or should it be files only (Gamelan offers both)?
