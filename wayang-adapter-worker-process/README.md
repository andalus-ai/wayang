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

## Build

The adapter requires the `wayang-worker-process` artifact from `andalus-ai/wayang-core`. The CI workflow checks out the current worker transport branch and installs its modules before building this opt-in profile:

```bash
mvn -B -Pwayang-core -pl wayang-adapter-worker-process -am verify
```

The temporary CI branch pin must be moved to the merged Core branch/release when the worker-process PR stack is merged and versioned.

## Runtime lifecycle ownership

Use `WorkerProcessExecutorManager` as the runtime-instance owner for configured local workers:

1. Build operator-controlled `WorkerProcessExecutorDefinition` values. Each definition contains an explicit process configuration and exact component binding.
2. Call `WorkerProcessExecutorManager.start(definitions)` during runtime assembly, before publishing readiness. Every worker must complete its exact HELLO/READY handshake.
3. Pass `manager.componentExecutorBindings()` to the existing `ComponentExecutorCatalog.resolve(...)` path together with the profile's other bindings. The manager does not create a parallel catalog or perform component selection.
4. Retain the manager for the lifetime of that runtime instance and call `close()` during shutdown.

Startup is all-or-nothing: duplicate component bindings are rejected before any process starts; if a later worker fails its handshake, previously started workers are closed in reverse order and no partial binding list is returned. Shutdown sends protocol-level `DRAIN` and requires a schema-valid `DRAINED` acknowledgement before bounded process cleanup. A missing or invalid acknowledgement is reported as an ungraceful drain and falls back to bounded termination. Workers are drained in reverse startup order; cleanup continues after an individual failure, and close is idempotent.

The manager is deliberately transport-adapter scoped and has no Quarkus dependency. A hosting runtime (for example, a generated runtime bootstrap or CDI lifecycle bean) must own it and tie successful startup to readiness and shutdown to the host lifecycle. Merely loading `WayangExtension` with `ServiceLoader` does not start worker processes. This keeps process creation explicit and prevents an extension-discovery side effect from launching operator-configured executables.
