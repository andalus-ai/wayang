# Worker Process Component Adapter

This opt-in adapter bridges the shared `wayang-core` local worker-process transport to Wayang's existing `ComponentExecutor` SPI.

## Ownership

- `wayang-core` owns the versioned worker protocol, JSONL framing, process supervision, handshake, invocation and cancellation primitives.
- `wayang-runtime` owns `ComponentExecutor`, component catalog resolution, workflow mapping and retry policy.
- This adapter owns the translation between those APIs. It does not resolve packages, choose implementations, install artifacts, or add another retry loop.

The module is included only by the `wayang-core` Maven profile. It is not part of the default runtime dependency set.

## Configure one exact component binding

`WorkerProcessComponentBinding` is operator-owned configuration. It binds one Wayang component/version to an exact worker ID, capability/version and implementation ID. Startup fails unless the worker handshake advertises that exact binding.

The binding also declares two explicit allowlists:

- `allowedInputNames`: top-level `ExecutionRequest.inputs` keys permitted to cross the process boundary. An empty set sends no inputs.
- `allowedContextAttributes`: optional metadata attributes permitted in the worker context. Tenant and correlation identifiers are handled separately; `traceparent` is validated and forwarded only when allowlisted.

The adapter deliberately does **not** forward `ExecutionRequest.configuration`, the serialized plan node, the full workflow variable map, environment, or arbitrary metadata. This avoids accidentally sending resolved credentials and unrelated workflow state. A future secret-broker integration must use scoped handles, not raw secret values.

Inputs and outputs use the worker protocol's typed-value envelopes (`type`, `schemaVersion`, `value`). Payload references are rejected on output until a payload broker is available; the adapter does not pretend it can dereference them.

## Invocation and failure mapping

- Successful typed outputs become `ComponentExecutionResult.Completed`.
- Contract/authorization rejections become `Rejected`.
- Known worker failures become `Failed`.
- Transport failures after dispatch become `Failed(..., retryable=false)` with an explicit unknown-outcome message.
- Worker retry advice is honored only when the exact implementation advertises idempotency **and** the request has an idempotency key. The adapter never retries; Gamelan/runtime policy remains authoritative.
- Worker error messages and raw diagnostics are not copied into workflow outputs.

This first adapter uses synchronous `ComponentExecutor.execute`. The Core cancellation handle is not wired into the synchronous SPI; cancellation propagation requires a separate runtime execution-lifecycle contract.

## Runtime bootstrap and ownership

Use `WorkerProcessRuntimeBootstrap.activate(...)` when a generated runtime enables the `wayang-core` profile. It performs these steps in order:

1. Load or accept the already profile-filtered `Extensions` set.
2. Start each operator-configured worker and validate its exact HELLO/READY identity and implementation binding.
3. Merge the resulting worker executor bindings with extension-provided bindings.
4. Resolve the requested component dependency closure and validate the complete `ComponentExecutorCatalog`.
5. Return `ComponentRuntimeAssembly.RuntimeComponents` only after catalog validation succeeds.

The returned runtime owns the worker manager as a lifecycle resource. The host must retain the runtime object and call `close()` during shutdown. If worker startup or catalog validation fails, already-started workers are closed and no ready runtime is returned. Shutdown drains workers in reverse startup order and falls back to bounded process termination when DRAINED is not acknowledged.

The generic `wayang-runtime` module has no dependency on the worker-process transport. Its assembly API accepts additional executor bindings and explicit `AutoCloseable` resources; the opt-in adapter supplies those resources. ServiceLoader discovery remains side-effect free and never launches a process.

Example:

```java
try (var runtime = WorkerProcessRuntimeBootstrap.activate(
        profile, classLoader, requestedComponentIds, workerDefinitions)) {
    // Publish readiness and serve requests using runtime.executors().
}
```

## Runtime health

Startup readiness and ongoing health are separate signals. A successful
`WorkerProcessRuntimeBootstrap.activate(...)` means every configured worker
completed its handshake and the component catalog was validated. It does not
guarantee that those processes remain alive afterwards.

The managed worker runtime exposes an on-demand health snapshot:

```java
WorkerProcessHealthSnapshot health = WorkerProcessRuntimeBootstrap.healthSnapshot(runtime);
if (!health.healthy()) {
    // Mark the runtime degraded and stop routing to unhealthy worker bindings.
}
```

The manager also runs one daemon monitor thread for the runtime. It checks
worker liveness at a bounded one-second interval and marks a READY session
UNHEALTHY when its process exits unexpectedly. The snapshot contains only
component IDs, lifecycle state, liveness and aggregate counts. It deliberately
omits PIDs, executable paths, arguments, environment values, stderr and
protocol payloads.

Before constructing and dispatching an invocation, the adapter checks
that the worker session is still READY and its process is alive. If not, the
executor returns a non-retryable failed result and does not send the request
to the worker. A process can still exit in the small interval after admission;
that outcome remains an unknown transport result and is never replayed here.

This health view is diagnostic, not a restart or retry policy. The adapter does
not restart a worker automatically, replay an invocation, or change the
component catalog after startup. Hosts should treat an unhealthy worker as a
degraded runtime and apply their explicit operator policy. The monitor is
stopped before graceful worker draining begins.

## Build

The adapter requires the `wayang-worker-process` artifact from `andalus-ai/wayang-core`. The CI workflow checks out the current worker transport branch and installs its modules before building this opt-in profile:

```bash
mvn -B -Pwayang-core -pl wayang-adapter-worker-process -am verify
```

The temporary CI branch pin must be moved to the merged Core branch/release when the worker-process PR stack is merged and versioned.


## Lifecycle events

Hosts may pass a `RuntimeEventListener` to either
`WorkerProcessRuntimeBootstrap.activate(..., listener)` overload or to
`WorkerProcessExecutorManager.start(definitions, listener)`. Existing overloads
remain source-compatible and use a no-op listener.

The runtime emits bounded `RuntimeLifecycleEvent` values for component readiness,
startup failure, unexpected process exit, invocation admission rejection,
draining and closure. Each event contains only an event type, component ID,
timestamp, bounded state and a stable code. It never contains process IDs,
commands, paths, environment values, stderr, exception messages, invocation IDs,
or workflow inputs/outputs.

Listeners run synchronously on the emitting thread and must return quickly.
They should hand expensive export or network work to their own bounded queue.
A listener's `RuntimeException` is isolated and cannot fail execution, health
monitoring or shutdown. This observer is deliberately not a durable event bus:
delivery is best-effort, events are not replayed, and no retry/restart policy is
introduced.
