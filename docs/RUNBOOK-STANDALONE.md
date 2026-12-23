# Runbook: the standalone release (`engine: embedded`)

For whoever runs a generated GAMELAN release with the embedded engine: one process, files on one volume. It is the community, demo and desktop edition
([DEPLOYMENT-MODES.md](architecture/DEPLOYMENT-MODES.md)); for several workers and a shared engine see the `cluster` topology there. Commands below use Docker or a
plain `java -jar`; the Kubernetes manifest (`deploy/kubernetes.yaml`) does the same things for you (one replica, `Recreate`, a volume claim).

**What is verified and what is not** is stated per section. Verified means a CI run (`gamelan-release-e2e`, `.github/scripts/e2e-gamelan-embedded.sh`, both wait
modes) did it against a real generated release. Everything else is reasoning from the design: treat it as a checklist to try on your own copy first.

## 1. What is state

| Where | What |
|---|---|
| `WAYANG_DATA_DIR` (`/data` in the image, default `./data`) | the whole state; **back up this directory** |
| `data/gamelan/workflow` | the engine's runs, history, snapshots and outbox |
| `data/gamelan/agent-context` | the engine's agent context |
| `data/state` (`WAYANG_STATE_DIR`; the image and the manifest set it) | tickets (`waits.json`), what finishes a wait (`wait-contexts.json`, `native` mode), poll cursors, schedule state, agent conversation memory (`memory-<hash>.json`), ratings |

Not state: **secrets** (environment, or files in `WAYANG_SECRETS_DIR`; the bundle and the data directory hold only `${secret:NAME}` references) and the **release
itself** (the image or jar). Conversation memory is chat text: protect the data directory and its backups like a chat log.

**One writer.** Never run two processes on one data directory, and never scale the Kubernetes Deployment above one replica.

## 2. Start, stop, probes

* `GET /healthz` is 200 once the JVM is up; `GET /readyz` is 200 once the workflows are deployed to the engine and every secret is present. A slow node can take
  minutes (the manifest allows 5).
* **Stop with SIGTERM.** `/readyz` turns 503 (`"draining": true`), new `/v1` and `/hooks` requests get `503` with `Retry-After`, running requests get
  `WAYANG_SHUTDOWN_GRACE_SECONDS` (default 20) and the process logs `drained` and exits. Give the platform longer than that: `docker stop -t 40` (Docker's
  default of 10 s cuts the drain short); the manifest sets 40 s. *Verified:* SIGTERM exits and logs `drained`.
* `kill -9` or a power cut is the crash path. *Verified:* a run that was waiting for a person survives it, see section 3.

## 3. After a restart: runs that were waiting

`WAYANG_WAIT_DURABILITY` decides (default `redispatch`; full table in DEPLOYMENT-MODES.md):

| Mode | After a restart | Mind |
|---|---|---|
| `redispatch` | the node that was waiting runs **again** and recreates its wait; with `WAYANG_STATE_DIR` set the person keeps the same ticket and token | what the node did before waiting happens twice; make those steps idempotent |
| `native` | the engine keeps the node waiting; the same files complete it; the node does **not** run again | needs `WAYANG_STATE_DIR` (the release refuses to start without it) |
| `none` | nothing: the run stays `RUNNING` without a ticket until cancelled | only for processes that never wait |

Completing a ticket right after a restart can answer `409` with `Retry-After` while its node is being restored: retry. A `404` or a `5xx` there is a bug, not a
window. *Verified:* the same ticket and token come back and the run completes, in `redispatch` and in `native`.

## 4. Backup and restore

**Backup (cold).**

1. Stop the release with SIGTERM and wait for the process to exit.
2. Copy the whole data directory: `tar -C /srv -cf backup.tar data`, or snapshot the volume with the Deployment at zero replicas.
3. Start the release again.

**Restore.**

1. Stop the release.
2. Move the current data directory aside (do not delete it until the restore is checked).
3. Extract the archive so that the directory is back where `WAYANG_DATA_DIR` points, and keep its owner (the image runs as uid 10001).
4. Start the release; check `/readyz`, `GET /v1/runs/{id}` of a run you know, and that a waiting run still lists its ticket.

Keep the same engine id on a restored host: `GAMELAN_ENGINE_ID` defaults to the release name, and a stable id is how a restart reclaims its own leases.

*Verified* (both wait modes): a run waiting for a person, a SIGTERM stop, an archive of the data directory, a wipe, a restore, a start: the run is `WAITING` with
the same ticket and completes. As a control, a start on an empty directory does not know the run. *Not verified:* copying a **running** release (files are being
written: do not), a volume snapshot instead of `tar`, restoring onto a different host or engine id, and any retention policy for finished runs (I found no setting
that prunes them: watch the volume's free space). Test a restore before you need one.

**When to back up:** before every upgrade (it is your rollback point), and on a schedule that matches how long your runs wait.

## 5. Upgrade and rollback

A release is built from one published bundle; `GET /v1/release` and the metric `wayang_build_info` show its digest.

**Upgrade.**

1. Back up (section 4). This copy is the rollback point.
2. Build or pull the new release.
3. Stop the old one with SIGTERM (Kubernetes `Recreate` does this).
4. Start the new one on the **same** data directory.
5. Check `/readyz`, that `GET /v1/release` shows the new digest, and that a run you know is where you left it.

At start the release deploys each process to the engine as `release~<process>` with a version made of the published version and a hash of its content, so a
changed process is a new definition rather than an overwrite.

**Rollback.** Stop the new release, restore the backup from step 1, start the previous release. Do not just start the old release on the new release's data: it may
have written state the old one cannot read. The price of a restore is that runs started and answers given since the backup are gone; decide that knowingly.

*Not verified:* an upgrade between two **different** releases has not been run (only stop, start and restore of the same release), so whether runs in flight keep the
definition version they started with, and whether an old release can read a newer one's state, are expectations, not results. Try it on a copy first.

## 6. What to watch

* Probes: `/healthz` (liveness), `/readyz` (readiness; 503 while draining or while a secret is missing).
* `GET /metrics` (Prometheus text; needs the API key, so scrape with a bearer token): `wayang_ready`, `wayang_draining`, `wayang_missing_secrets`,
  `wayang_http_requests_total{route,method,code}`, `wayang_http_request_duration_seconds`, `wayang_http_in_flight_requests`, `wayang_http_queue_size`,
  `wayang_uptime_seconds`, `jvm_memory_heap_used_bytes`, `jvm_threads_live`, `wayang_build_info`.
* Starting points for alerts (suggestions, not shipped): `wayang_ready == 0` for 5 minutes after start; `wayang_draining == 1` for longer than the grace period;
  a rising `wayang_http_requests_total{code=~"5.."}`; `wayang_missing_secrets > 0`; heap near the container limit; **free space on the data volume** (a platform
  metric: the release does not export it).
* Logs are JSON lines on stderr (`requestId`, `method`, `path`, `status`, `durationMs`; never bodies, keys or task tokens). Pass `X-Request-Id` from your gateway
  to correlate. Set `OTEL_EXPORTER_OTLP_ENDPOINT` to export spans.

## 7. Symptoms

| You see | Check |
|---|---|
| `/readyz` 503 after start | `wayang_missing_secrets` and the `/readyz` body (a secret is missing), or the engine is still deploying the workflows (retries for `WAYANG_GAMELAN_DEPLOY_MINUTES`, default 10) |
| a run stays `RUNNING` with no ticket after a restart | the wait mode (`none` does nothing) or the node is still being restored; in `redispatch` give it a moment |
| completing a ticket answers `409` | the restore window after a restart: retry after `Retry-After` |
| the container restarts in a loop with a permission error | the data directory must be writable by uid 10001 (the image does `chown`; a Kubernetes volume needs `fsGroup: 10001`, which the manifest sets) |
| `503` on every `/v1` call | the release is draining (SIGTERM was sent) or the engine is not up yet |
| odd behaviour with two instances | two writers on one directory: stop one |
